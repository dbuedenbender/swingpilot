def buildLog = new File(basedir, 'build.log')
def marker = new File(basedir, 'target/run-marker.txt')
assert marker.isFile() : 'run marker is missing\n' + (buildLog.isFile() ? buildLog.text : '')
def text = marker.text
assert text =~ /(?m)^args=.*-javaagent:.*port=0,token=auto,readonly=true/ : text
assert text =~ /(?m)^registry=.*"port"\s*:\s*[1-9][0-9]*/ : text
assert text =~ /(?m)^registry=.*"token"\s*:\s*"[0-9a-f]{64}"/ : text
assert text =~ /(?m)^health=.*"readonly"\s*:\s*true/ : text
assert text =~ /(?m)^health=.*"audit"\s*:\s*false/ : text
def classpathLine = text.readLines().find { it.startsWith('classpath=') }
assert classpathLine.contains(new File(basedir, 'target/classes').absolutePath) : classpathLine
assert buildLog.isFile() && buildLog.text.contains('Started example.run.RunApp') : buildLog.text
assert buildLog.text.contains('exit') || buildLog.text.contains('exited with code 0') : buildLog.text
assert buildLog.text.contains('SwingPilot mode: readonly=true') : buildLog.text
assert buildLog.text.contains('Read-only mode: actions are rejected') : buildLog.text
assert buildLog.text.contains('-Dswingpilot.readonly=false') : buildLog.text
