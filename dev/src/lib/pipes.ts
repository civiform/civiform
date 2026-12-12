// Broken pipes on the CLI's own stdout and stderr.

// A reader that stops early (`bin/sbt-native --help | head`) closes the pipe. Like a
// shell script killed by SIGPIPE in a pipeline, stop quietly; exit 0 so
// `cmd | head` and `cmd | grep -q` see no error from the CLI itself.
export function exitOnBrokenPipe(
  stream: NodeJS.EventEmitter,
  exit: (code: number) => void = (code) => process.exit(code),
): void {
  stream.on('error', (error: NodeJS.ErrnoException) => {
    if (error.code === 'EPIPE') {
      exit(0)
      return
    }

    throw error
  })
}
