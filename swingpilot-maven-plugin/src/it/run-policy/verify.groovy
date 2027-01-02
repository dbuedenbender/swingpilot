def buildLog = new File(basedir, 'build.log')
def marker = new File(basedir, 'target/run-marker.txt')
assert marker.isFile() : 'run marker is missing\n' + (buildLog.isFile() ? buildLog.text : '')
def text = marker.text
def log = buildLog.isFile() ? buildLog.text : ''
def audit = new File(basedir, 'target/swingpilot-audit.jsonl').absolutePath
assert text =~ /(?m)^args=.*-javaagent:.*readonly=false,strictSelectors=true,hotreload=true/ : text
assert text.contains('-Dswingpilot.deny=printButton,text=Delete all') : text
assert text.contains('-Dswingpilot.hotreloadFolders=') : text
assert text.contains('-Dswingpilot.auditFile=' + audit) : text
assert text =~ /(?m)^health=.*"readonly"\s*:\s*false/ : text
assert text =~ /(?m)^health=.*"strictSelectors"\s*:\s*true/ : text
assert text =~ /(?m)^health=.*"hotreload"\s*:\s*true/ : text
assert text =~ /(?m)^health=.*"hotreloadFolders"/ : text
assert text =~ /(?m)^health=.*"audit"\s*:\s*true/ : text
assert text =~ /(?m)^post=status=404 .*NODE_NOT_FOUND/ : text
assert log.contains('SwingPilot mode: readonly=false, strictSelectors=true, denyPatterns=2, auditFile=' + audit + ', hotreload=true, hotreloadFolders=1') : log
assert log.contains('Actions are allowed (readonly=false)') : log
assert log.contains('Hot reload is enabled') : log
assert log.contains('[swingpilot] readonly=false dangerous=false strictSelectors=true token=true denyPatterns=2 hotreload=true hotreloadFolders=1') : log
def auditLog = new File(basedir, 'target/swingpilot-audit.jsonl')
assert auditLog.isFile() : 'audit file is missing\n' + log
def auditText = auditLog.text
assert auditText.contains('"event":"request"') : auditText
assert auditText.contains('/click') : auditText
assert auditText.contains('NODE_NOT_FOUND') : auditText
