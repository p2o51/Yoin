package com.gpo.yoin.ui.landing.guide

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

internal fun signingCertificateSha1s(context: Context): List<String> = runCatching {
    val signingInfo = context.packageManager
        .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        .signingInfo ?: return@runCatching emptyList()
    val certificates = if (signingInfo.hasMultipleSigners()) {
        signingInfo.apkContentsSigners
    } else {
        // Hybrid signing exposes PQC as current; its classical keys remain in the history.
        signingInfo.signingCertificateHistory?.takeIf { it.isNotEmpty() }
            ?: signingInfo.apkContentsSigners
    }
    certificates.orEmpty().map { certificate ->
        formatFingerprint(MessageDigest.getInstance("SHA-1").digest(certificate.toByteArray()))
    }.distinct()
}.getOrDefault(emptyList())
