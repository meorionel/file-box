import { spawn } from 'node:child_process'
import { createRequire } from 'node:module'
import { dirname, resolve } from 'node:path'
import { constants } from 'node:os'
import { workerdRuntime } from './workerd-runtime.mjs'

const require = createRequire(import.meta.url)
const packagePath = require.resolve('cf/package.json')
const cli = resolve(dirname(packagePath), require(packagePath).bin.cf)
const runtime = workerdRuntime(cli)
const child = spawn(runtime.command, [...runtime.args, 'dev', ...process.argv.slice(2)], {
  stdio: 'inherit',
})

// Keep the interactive CLI's output and Ctrl+C behavior through the wrapper.
const interrupt = () => child.kill('SIGINT')
const terminate = () => child.kill('SIGTERM')
process.on('SIGINT', interrupt)
process.on('SIGTERM', terminate)
child.on('error', (error) => {
  console.error(`Could not start cf dev: ${error.message}`)
  process.exitCode = 1
})
child.on('close', (code, signal) => {
  process.removeListener('SIGINT', interrupt)
  process.removeListener('SIGTERM', terminate)
  process.exitCode = code ?? (signal ? 128 + (constants.signals[signal] ?? 1) : 1)
})
