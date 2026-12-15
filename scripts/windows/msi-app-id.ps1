# Gives the MSI's shortcuts Yoin's AppUserModelID (YOI-80): every row of the MSI's Shortcut table (the Start menu
# and desktop shortcuts jpackage made) gets System.AppUserModel.ID = -AppId through the MsiShortcutProperty table,
# which is what WiX's <ShortcutProperty> compiles to. Windows Installer writes it into Yoin.lnk on install; the
# shell then maps the running app's id (WindowsAppIdentity.kt sets the same one) to the shortcut's name "Yoin" and
# its icon, so the media flyout and the lock screen stop showing "Yoin.exe".
#
# jpackage generates the shortcuts in code (no template to add a property to), so the property goes into the built
# MSI instead. desktopApp/build.gradle.kts runs this after packageMsi; it is idempotent.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/windows/msi-app-id.ps1 -MsiDir <dir> -AppId com.gpo.yoin.Yoin
param(
    [Parameter(Mandatory = $true)][string]$MsiDir,
    [Parameter(Mandatory = $true)][string]$AppId
)
$ErrorActionPreference = "Stop"
Add-Type @"
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
public static class YoinMsi {
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiOpenDatabaseW(string path, IntPtr persist, out IntPtr db);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiDatabaseOpenViewW(IntPtr db, string query, out IntPtr view);
    [DllImport("msi.dll")] static extern uint MsiViewExecute(IntPtr view, IntPtr record);
    [DllImport("msi.dll")] static extern uint MsiViewFetch(IntPtr view, out IntPtr record);
    [DllImport("msi.dll")] static extern uint MsiViewClose(IntPtr view);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiRecordGetStringW(IntPtr record, uint field, StringBuilder value, ref uint size);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiRecordSetStringW(IntPtr record, uint field, string value);
    [DllImport("msi.dll")] static extern IntPtr MsiCreateRecord(uint fields);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern int MsiDatabaseIsTablePersistentW(IntPtr db, string table);
    [DllImport("msi.dll")] static extern uint MsiDatabaseCommit(IntPtr db);
    [DllImport("msi.dll")] static extern uint MsiCloseHandle(IntPtr handle);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiGetSummaryInformationW(IntPtr db, string path, uint updates, out IntPtr info);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiSummaryInfoGetPropertyW(IntPtr info, uint property, out uint type, out int value, IntPtr time, StringBuilder text, ref uint size);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern uint MsiSummaryInfoSetPropertyW(IntPtr info, uint property, uint type, int value, IntPtr time, string text);
    [DllImport("msi.dll")] static extern uint MsiSummaryInfoPersist(IntPtr info);

    static void Check(uint r, string what) { if (r != 0) throw new Exception(what + " failed: " + r); }

    static void Run(IntPtr db, string sql, params string[] args) {
        IntPtr view;
        Check(MsiDatabaseOpenViewW(db, sql, out view), sql);
        IntPtr rec = IntPtr.Zero;
        if (args.Length > 0) {
            rec = MsiCreateRecord((uint)args.Length);
            for (int i = 0; i < args.Length; i++) Check(MsiRecordSetStringW(rec, (uint)(i + 1), args[i]), "MsiRecordSetString");
        }
        try { Check(MsiViewExecute(view, rec), sql); }
        finally { if (rec != IntPtr.Zero) MsiCloseHandle(rec); MsiViewClose(view); MsiCloseHandle(view); }
    }

    static List<string> Column(IntPtr db, string sql) {
        var result = new List<string>();
        IntPtr view;
        Check(MsiDatabaseOpenViewW(db, sql, out view), sql);
        Check(MsiViewExecute(view, IntPtr.Zero), sql);
        IntPtr rec;
        while (MsiViewFetch(view, out rec) == 0) {
            var sb = new StringBuilder(256); uint size = 256;
            Check(MsiRecordGetStringW(rec, 1, sb, ref size), "MsiRecordGetString");
            result.Add(sb.ToString());
            MsiCloseHandle(rec);
        }
        MsiViewClose(view); MsiCloseHandle(view);
        return result;
    }

    // Returns the shortcuts stamped.
    public static List<string> Stamp(string path, string appId) {
        IntPtr db;
        Check(MsiOpenDatabaseW(path, (IntPtr)1 /* MSIDBOPEN_TRANSACT */, out db), "MsiOpenDatabase " + path);
        try {
            var shortcuts = Column(db, "SELECT `Shortcut` FROM `Shortcut`");
            if (MsiDatabaseIsTablePersistentW(db, "MsiShortcutProperty") != 1 /* MSICONDITION_TRUE */) {
                Run(db, "CREATE TABLE `MsiShortcutProperty` (`MsiShortcutProperty` CHAR(72) NOT NULL, `Shortcut_` CHAR(72) NOT NULL, " +
                    "`PropertyKey` LONGCHAR NOT NULL, `PropVariantValue` LONGCHAR NOT NULL PRIMARY KEY `MsiShortcutProperty`)");
            }
            Run(db, "DELETE FROM `MsiShortcutProperty` WHERE `PropertyKey` = ?", "System.AppUserModel.ID");
            for (int i = 0; i < shortcuts.Count; i++) {
                Run(db, "INSERT INTO `MsiShortcutProperty` (`MsiShortcutProperty`, `Shortcut_`, `PropertyKey`, `PropVariantValue`) VALUES (?, ?, ?, ?)",
                    "YoinAppUserModelId" + i, shortcuts[i], "System.AppUserModel.ID", appId);
            }
            // MsiShortcutProperty is a Windows Installer 5.0 table: the package says it needs 5.0 (Windows 7 and later).
            IntPtr info;
            Check(MsiGetSummaryInformationW(db, null, 1, out info), "MsiGetSummaryInformation");
            try {
                uint type; int version; var text = new StringBuilder(8); uint size = 8;
                Check(MsiSummaryInfoGetPropertyW(info, 14 /* PID_PAGECOUNT */, out type, out version, IntPtr.Zero, text, ref size), "PID_PAGECOUNT");
                if (version < 500) {
                    Check(MsiSummaryInfoSetPropertyW(info, 14, 3 /* VT_I4 */, 500, IntPtr.Zero, null), "set PID_PAGECOUNT");
                    Check(MsiSummaryInfoPersist(info), "MsiSummaryInfoPersist");
                }
            } finally { MsiCloseHandle(info); }
            Check(MsiDatabaseCommit(db), "MsiDatabaseCommit");
            return shortcuts;
        } finally { MsiCloseHandle(db); }
    }

    public static List<string> Read(string path) {
        IntPtr db;
        Check(MsiOpenDatabaseW(path, IntPtr.Zero /* MSIDBOPEN_READONLY */, out db), "MsiOpenDatabase " + path);
        try {
            return Column(db, "SELECT `PropVariantValue` FROM `MsiShortcutProperty` WHERE `PropertyKey` = 'System.AppUserModel.ID'");
        } finally { MsiCloseHandle(db); }
    }
}
"@
$msis = @(Get-ChildItem -Path $MsiDir -Filter *.msi)
if ($msis.Count -eq 0) { throw "no MSI in $MsiDir" }
foreach ($msi in $msis) {
    $shortcuts = [YoinMsi]::Stamp($msi.FullName, $AppId)
    if ($shortcuts.Count -eq 0) { throw "$($msi.Name) has no shortcuts to give $AppId" }
    $ids = [YoinMsi]::Read($msi.FullName)
    if ($ids.Count -ne $shortcuts.Count -or @($ids | Where-Object { $_ -ne $AppId }).Count -ne 0) { throw "$($msi.Name): stamped $($ids -join ',')" }
    Write-Host "$($msi.Name): System.AppUserModel.ID=$AppId on $($shortcuts.Count) shortcut(s) ($($shortcuts -join ', '))"
}
