File buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def text = buildLog.text
assert text.contains('swingpilot:help') : text
assert text.contains('detail (type: boolean, default: false, property: ${detail})') : text
assert text.contains('goal (type: java.lang.String, property: ${goal})') : text
assert !text.contains('swingpilot:does-not-exist') : text
