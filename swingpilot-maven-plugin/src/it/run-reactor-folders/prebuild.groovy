// The main module is built on its own (invoker.project=app/pom.xml), so the shared module is only available
// through its compiled output folder and an installed jar for the application class path. The hot reload test
// changes the file in lib/target/classes while the application still has the original class from the jar.
def classes = new File(basedir, 'lib/target/classes')
classes.mkdirs()
def source = new File(basedir, 'lib/src/main/java/example/multi/lib/Greeting.java').text
def sourceFile = new File(basedir, 'build-tmp/src/example/multi/lib/Greeting.java')
sourceFile.parentFile.mkdirs()
sourceFile.setText(source, 'UTF-8')
def compiler = javax.tools.ToolProvider.getSystemJavaCompiler()
assert compiler != null : 'the integration test needs a JDK with javac'
def errors = new ByteArrayOutputStream()
def code = compiler.run(null, null, errors, '-source', '8', '-target', '8', '-d', classes.absolutePath,
        sourceFile.absolutePath)
assert code == 0 : errors.toString('UTF-8')
def classFile = new File(classes, 'example/multi/lib/Greeting.class')
assert classFile.isFile() : 'compiled Greeting.class is missing'
def repository = new File(basedir, '../../local-repo')
repository.mkdirs()
def artifactDir = new File(repository,
        'io/github/dbuedenbender/swingpilot/it/run-reactor-folders-lib/1.0.0')
artifactDir.mkdirs()
def jar = new File(artifactDir, 'run-reactor-folders-lib-1.0.0.jar')
def out = new java.util.jar.JarOutputStream(new FileOutputStream(jar))
try {
    out.putNextEntry(new java.util.zip.ZipEntry('example/multi/lib/Greeting.class'))
    out.write(classFile.bytes)
    out.closeEntry()
} finally {
    out.close()
}
new File(artifactDir, 'run-reactor-folders-lib-1.0.0.pom').setText(
        '<project xmlns="http://maven.apache.org/POM/4.0.0">'
        + '<modelVersion>4.0.0</modelVersion>'
        + '<groupId>io.github.dbuedenbender.swingpilot.it</groupId>'
        + '<artifactId>run-reactor-folders-lib</artifactId><version>1.0.0</version></project>', 'UTF-8')
