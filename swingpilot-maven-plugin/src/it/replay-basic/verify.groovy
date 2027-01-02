def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains(':replay') : log
assert log.contains('Endpoint ready on http://127.0.0.1:') : log
assert log.contains('Replay passed for health.json') : log
assert log.contains('Replay passed for empty.json') : log
assert !log.contains('invoker-plain-value-64') : 'variable value from file was printed'

def healthReport = new File(basedir, 'target/swingpilot-reports/health.xml')
def emptyReport = new File(basedir, 'target/swingpilot-reports/empty.xml')
assert healthReport.isFile() : 'health report is missing\n' + log
assert emptyReport.isFile() : 'empty report is missing\n' + log
def xml = healthReport.getText('UTF-8')
assert xml.contains('tests="1"') && xml.contains('failures="0"') : xml

def pidFile = new File(basedir, 'target/app.pid')
assert pidFile.isFile() : 'application pid marker is missing'
long pid = pidFile.text.trim().toLong()
boolean alive = false
try {
    def processHandle = Class.forName('java.lang.ProcessHandle')
    def optional = processHandle.getMethod('of', long.class).invoke(null, pid)
    if (optional.isPresent()) {
        alive = processHandle.getMethod('isAlive').invoke(optional.get())
    }
} catch (Throwable ignored) {
    // older JVM: cannot check, the stop is verified by the unit tests
}
assert !alive : 'application process ' + pid + ' is still running'
