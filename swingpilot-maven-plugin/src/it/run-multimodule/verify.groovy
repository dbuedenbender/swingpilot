import java.util.regex.Pattern

def buildLog = new File(basedir, 'build.log')
def marker = new File(basedir, 'app/target/run-marker.txt')
assert marker.isFile() : 'run marker is missing\n' + (buildLog.isFile() ? buildLog.text : '')
def text = marker.text
assert text =~ /(?m)^lib=hello from lib$/ : text
assert text =~ /(?m)^args=.*-javaagent:.*port=0,token=auto/ : text
assert text =~ /(?m)^registry=.*"port"\s*:\s*[1-9][0-9]*/ : text
assert text =~ /(?m)^registry=.*"token"\s*:\s*"[0-9a-f]{64}"/ : text
def classpathLine = text.readLines().find { it.startsWith('classpath=') }
assert classpathLine != null : text
def entries = classpathLine.substring('classpath='.length()).split(Pattern.quote(File.pathSeparator)) as List
def normalized = entries.collect { it.replace('\\', '/') }
def appClasses = normalized.findIndexOf { it.endsWith('/app/target/classes') }
def libClasses = normalized.findIndexOf { it.endsWith('/lib/target/classes') }
assert appClasses >= 0 : classpathLine
assert libClasses >= 0 : classpathLine
def libJar = normalized.findIndexOf { it.contains('run-multimodule-lib') && it.endsWith('.jar') && !it.endsWith('/lib/target/classes') }
if (libJar >= 0) {
    assert libClasses < libJar : 'lib classes folder must come before its jar: ' + classpathLine
}
assert buildLog.isFile() && buildLog.text.contains('Skipping run-multimodule') : buildLog.text
assert buildLog.text.contains('Skipping run-multimodule-lib') : buildLog.text
assert buildLog.text.contains('Started example.multi.App') : buildLog.text
