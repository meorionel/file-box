import { existsSync } from 'node:fs'
import { createRequire } from 'node:module'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'

/** Run a Node CLI in an environment where the installed workerd can start. */
export function workerdRuntime(cli) {
  const pluginRequire = createRequire(import.meta.resolve('@cloudflare/vite-plugin'))
  const miniflareRequire = createRequire(pluginRequire.resolve('miniflare'))
  const binary = process.env.MINIFLARE_WORKERD_PATH || miniflareRequire('workerd').default
  const probe = spawnSync(binary, ['--version'], { encoding: 'utf8', timeout: 10_000 })
  if (!probe.error && probe.status === 0) return { command: process.execPath, args: [cli] }

  if (process.env.MINIFLARE_WORKERD_PATH) {
    throw new Error('MINIFLARE_WORKERD_PATH points to a runtime that cannot start; check that executable first.')
  }
  if (process.platform !== 'linux' || !existsSync('/etc/NIXOS')) {
    throw new Error(`workerd cannot start (${probe.error?.message ?? `exit ${probe.status}`}): ${probe.stderr?.trim() || 'Check the installed workerd binary and system libraries.'}`)
  }

  // The stock npm binary expects /lib64/ld-linux*. NixOS intentionally has no
  // standard loader there. Use a project-owned FHS environment, not a patched
  // node_modules binary (Bun may hard-link those files into its package cache).
  console.error('[filebox] workerd cannot start on native NixOS; preparing the project FHS runtime (cached after the first build).')
  const config = fileURLToPath(new URL('../nix-runtime.nix', import.meta.url))
  const build = spawnSync('nix-build', [config, '--no-out-link'], {
    encoding: 'utf8', stdio: ['ignore', 'pipe', 'inherit'],
  })
  if (build.error || build.status !== 0) {
    throw new Error('Could not build the NixOS runtime. Ensure nix-build and <nixpkgs> are available; see README.md, NixOS section.')
  }
  const storePath = build.stdout.trim().split('\n').at(-1)
  if (!storePath?.startsWith('/nix/store/')) throw new Error('nix-build did not return a runtime store path.')
  return {
    command: join(storePath, 'bin/filebox-runtime'),
    // Arguments, including the token, stay separate from shell source.
    args: ['-c', 'exec "$@"', 'filebox-cli', process.execPath, cli],
  }
}
