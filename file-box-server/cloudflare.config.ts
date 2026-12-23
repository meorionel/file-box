import { env } from 'node:process'
import * as testEntrypoint from './tests/realtime.worker.ts' with { type: 'cf-worker' }
import { bindings, defineConfig, exports } from 'cf/config'
import * as entrypoint from './src/index.ts' with { type: 'cf-worker' }

export default defineConfig({
  worker: {
    name: 'file-box-server',
    compatibilityDate: '2026-12-17',
    entrypoint: env.FILEBOX_REALTIME_TEST === '1' ? testEntrypoint : entrypoint,
    exports: {
      FileEvents: exports.durableObject({ storage: 'sqlite' }),
    },
    env: {
      FILES: bindings.r2(),
      API_TOKEN: bindings.secret(),
    },
  },
})
