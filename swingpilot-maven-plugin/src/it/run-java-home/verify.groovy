def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains('Started example.javahome.JavaHomeApp') : log
assert log.contains('Java: ') && log.contains('(parameter javaHome)') : log
assert log =~ /(?m)^\[INFO\] Java version: .*version "/ : log

def marker = new File(basedir, 'target/run-marker.txt')
assert marker.isFile() : 'run marker is missing\n' + log
def text = marker.text
assert text =~ /(?m)^java.home=.+/ : text
assert text =~ /(?m)^java.version=.+/ : text
assert text =~ /(?m)^args=.*-javaagent:.*port=0,token=auto/ : text
