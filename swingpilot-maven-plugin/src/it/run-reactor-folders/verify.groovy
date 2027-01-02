import java.nio.file.Paths

def buildLog = new File(basedir, 'build.log')
def marker = new File(basedir, 'app/target/run-marker.txt')
assert marker.isFile() : 'run marker is missing\n' + (buildLog.isFile() ? buildLog.text : '')
def text = marker.text
def log = buildLog.isFile() ? buildLog.text : ''
assert text =~ /(?m)^before=hello from lib$/ : text
assert text =~ /(?m)^after=hello from reloaded lib$/ : text
assert text =~ /(?m)^reload=status=200 .*"outcome"\s*:\s*"applied"/ : text
assert text =~ /(?m)^reload=.*"changed"\s*:\s*\["example\.multi\.lib\.Greeting"\]/ : text
def foldersLine = text.readLines().find { it.startsWith('hotreloadFolders=') }
assert foldersLine != null : text
def folders = foldersLine.substring('hotreloadFolders='.length()).split(',').collect {
    it.trim().replace('\\', '/')
}
def appClasses = new File(basedir, 'app/target/classes').absolutePath.replace('\\', '/')
def libClasses = new File(basedir, 'lib/target/classes').absolutePath.replace('\\', '/')
assert folders.any { it == appClasses } : foldersLine
assert folders.any { it == libClasses } : foldersLine
def normalizedLog = log.replace('\\', '/')
assert normalizedLog.contains('Hot reload class folders (Maven reactor):') : log
assert normalizedLog.contains(appClasses) : log
assert normalizedLog.contains(libClasses) : log
assert log.contains('Started example.multi.App') : log
