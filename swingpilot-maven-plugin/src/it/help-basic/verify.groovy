File buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def text = buildLog.text
assert text.contains('swingpilot:help') : text
assert text.contains('swingpilot:run') : text
assert text.contains('This plugin has 2 goals:') : text
assert text.contains('Available parameters:') : text
for (name in ['detail', 'goal', 'indentSize', 'lineLength', 'mainClass', 'javaHome']) {
    assert text.contains(name) : 'missing parameter ' + name
}
