// Apple Music Phase 0 probe hook (docs/applemusic.md). Spike branch spike/am-probe only: never merged.
//
// `aa start ... --ps yoinAmProbe "--canary --cxx"` runs libmusickit_probe_napi.so on a TaskPool thread.
// A normal launch never reaches the dynamic import, so the Apple libraries are never loaded.
import { taskpool } from '@kit.ArkTS';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { Want } from '@kit.AbilityKit';

const DOMAIN = 0xA51
const TAG = 'MusicKitProbe'

@Concurrent
async function runProbeInWorker(flags: string): Promise<string> {
  // Lazy: the .so (and through it the Apple pair) is dlopened only here.
  const probe: ESObject = await import('libmusickit_probe_napi.so')
  const report: string = probe.default.run(flags)
  return report
}

let started = false

export function amProbeFlags(want: Want): string | undefined {
  const params = want.parameters
  if (params === undefined) return undefined
  const flags = params['yoinAmProbe']
  return typeof flags === 'string' ? flags as string : undefined
}

export function maybeRunAmProbe(want: Want): void {
  const flags = amProbeFlags(want)
  if (flags === undefined || started) return
  started = true
  hilog.info(DOMAIN, TAG, 'ArkTS: probe start flags=%{public}s', flags)
  taskpool.execute(runProbeInWorker, flags).then((result: Object) => {
    const report = result as string
    // Each line already went to hilog from native code; this marks a clean return.
    hilog.info(DOMAIN, TAG, 'ArkTS: probe returned (%{public}d chars)', report.length)
  }).catch((e: BusinessError) => {
    hilog.error(DOMAIN, TAG, 'ArkTS: probe failed code=%{public}s message=%{public}s', `${e.code}`, `${e.message}`)
  })
}
