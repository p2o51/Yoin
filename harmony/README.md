# Yoin for HarmonyOS (`harmony/`)

Flutter UI (`3.41.10-ohos-1.0.1`) + ArkTS host modules (`ohos/`, API 26: playback, AVSession, background task, Asset Store `SecretStore`, `AVCastPickerHelper`, cards). Guardrail checks live in `test/architecture_guardrail_test.dart`.

## Toolchain

| Piece | Version | Where |
| --- | --- | --- |
| Flutter for OpenHarmony | 3.41.10-ohos-1.0.1 (Dart 3.11.5) | `~/Developer/flutter_ohos` |
| DevEco Studio | **26.0.0 or newer** (API 26) | `/Applications/DevEco-Studio.app` |
| Yoin Symbols | sibling checkout | `../../yoin-symbols/flutter` |

```sh
source ~/Developer/flutter_ohos/ohos-env.sh
flutter analyze && flutter test
flutter build hap --release && hdc -t <device-id> install -r build/ohos/hap/entry-default-signed.hap
hdc -t <device-id> shell aa start -a EntryAbility -b com.gpo.yoin
```

Do not set `FLUTTER_STORAGE_BASE_URL` to the Huawei OBS: OHOS artifacts already come from `FLUTTER_OHOS_STORAGE_BASE_URL`, while upstream Flutter artifacts must stay on the default storage.

## Signing

Debug installs use a machine-local DevEco signature (`~/.ohos/config/default_ohos_*`) in `ohos/build-profile.json5`; never commit `signingConfigs`.
