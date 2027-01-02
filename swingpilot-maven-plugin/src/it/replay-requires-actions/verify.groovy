def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains('swingpilot:replay needs actions to run plans') : log
assert log.contains('-Dswingpilot.readonly=false') : log
assert !new File(basedir, 'target/app.pid').exists() : 'the application must not start'
