// Lets node run the app's ArkTS as it is: `.ets` files with their types taken off, and the system's kits (and the
// native library) replaced by the ones in system.mjs.
import { existsSync, readFileSync } from 'node:fs';
import { registerHooks, stripTypeScriptTypes } from 'node:module';
import { fileURLToPath, pathToFileURL } from 'node:url';

const system = new URL('./system.mjs', import.meta.url).href;

// Imports name interfaces too, which are gone once the types are off: those come out undefined, and nobody asks.
const importOf = /^import\s+(?:(\w+)\s*,\s*)?\{([^}]*)\}\s+from\s+'([^']+)';/gm;

registerHooks({
  resolve(specifier, context, next) {
    if (specifier.startsWith('@kit.') || specifier.startsWith('@ohos/') || specifier === 'libyoinsing.so') return { url: system, shortCircuit: true };
    if (specifier.startsWith('.') && context.parentURL?.endsWith('.ets')) {
      const url = new URL(`${specifier}.ets`, context.parentURL);
      if (existsSync(fileURLToPath(url))) return { url: url.href, format: 'module', shortCircuit: true };
    }
    return next(specifier, context);
  },
  load(url, context, next) {
    if (!url.endsWith('.ets')) return next(url, context);
    let n = 0;
    const source = readFileSync(fileURLToPath(url), 'utf8').replace(importOf, (_, whole, names, from) => {
      const id = `$import${n++}`;
      const first = whole === undefined ? '' : `const ${whole} = ${id}.default;`;
      return `import * as ${id} from '${from}'; ${first} const { ${names.replaceAll(/\s+/g, ' ').replaceAll(' as ', ': ')} } = ${id};`;
    });
    return { format: 'module', shortCircuit: true, source: stripTypeScriptTypes(source, { mode: 'transform' }) };
  },
});

export const app = (path) => pathToFileURL(`${process.cwd()}/ohos/entry/src/main/ets/yoin/${path}`).href;
