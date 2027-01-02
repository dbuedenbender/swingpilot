def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains('Replay failed for fail.json') : log
assert log.contains('SwingPilot replay failed for: fail.json') : log

def report = new File(basedir, 'target/swingpilot-reports/fail.xml')
assert report.isFile() : 'JUnit report is missing\n' + log
def xml = report.getText('UTF-8')
assert xml.contains('<failure ') && xml.contains('swing_unknown') : xml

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
assert !alive : 'application process ' + pid + ' is still running after a failed plan'
