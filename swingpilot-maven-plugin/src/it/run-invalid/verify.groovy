def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains('Invalid value for readonly') : log
assert log.contains("'yes'") : log
assert log.contains('expected true or false') : log
assert !new File(basedir, 'target/run-marker.txt').exists() : 'the application must not start'
