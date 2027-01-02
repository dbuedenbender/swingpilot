File buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def text = buildLog.text
assert text.contains('swingpilot:help') : text
assert text.contains('swingpilot:run') : text
assert text.contains('swingpilot:replay') : text
assert text.contains('swingpilot:setup') : text
assert text.contains('swingpilot:uninstall') : text
assert text.contains('This plugin has 5 goals:') : text
assert text.contains('Available parameters:') : text
for (name in ['detail', 'goal', 'indentSize', 'lineLength', 'mainClass', 'javaHome', 'mcpJavaHome',
        'readonly', 'deny', 'strictSelectors', 'hotreload', 'hotreloadFolders', 'auditFile',
        'plans', 'varEnv', 'varFile', 'startupTimeout', 'planTimeout', 'reportsDirectory',
        'screenshotsDirectory', 'clients', 'userHome', 'installDir', 'yes', 'url', 'token']) {
    assert text.contains(name) : 'missing parameter ' + name
}
