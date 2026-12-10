import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.spi.ToolProvider;

class Build {
    public static void main(String[] args) throws Exception {
        if (args.length > 1 || (args.length == 1 && !args[0].equals("test"))) {
            System.err.println("Usage: java Build.java [test]");
            System.exit(2);
        }
        Path build = Files.createDirectories(Path.of("build")).toAbsolutePath();
        Path staging = Files.createTempDirectory(build, "compile-");
        int result = 0;
        try {
            Path classes = Files.createDirectory(staging.resolve("classes"));
            compile(classes, Path.of("src"));
            Path jar = build.resolve("campus-checkout.jar");
            tool("jar", "--create", "--file", jar.toString(), "--main-class", "campus.Main", "-C", classes.toString(), ".");
            System.out.println("Built " + jar);

            if (args.length == 1) {
                Path testClasses = Files.createDirectory(staging.resolve("tests"));
                compile(testClasses, Path.of("src"), Path.of("tests"));
                String java = ProcessHandle.current().info().command().orElse("java");
                result = new ProcessBuilder(java, "-Djava.awt.headless=true", "-classpath", testClasses.toString(), "campus.CheckoutTests")
                    .inheritIO().start().waitFor();
            }
        } finally {
            if (!staging.toAbsolutePath().normalize().getParent().equals(build)) {
                throw new IOException("Unexpected staging directory");
            }
            List<Path> paths;
            try (var walk = Files.walk(staging)) {
                paths = walk.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path path : paths) Files.deleteIfExists(path);
        }
        if (result != 0) System.exit(result);
    }

    private static void compile(Path output, Path... sourceRoots) throws IOException {
        List<String> options = new ArrayList<>(List.of("--release", "17", "-encoding", "UTF-8", "-d", output.toString()));
        for (Path sources : sourceRoots) {
            try (var files = Files.walk(sources)) {
                files.filter(path -> path.toString().endsWith(".java")).sorted().map(Path::toString).forEach(options::add);
            }
        }
        tool("javac", options.toArray(String[]::new));
    }

    private static void tool(String name, String... arguments) {
        int result = ToolProvider.findFirst(name).orElseThrow().run(System.out, System.err, arguments);
        if (result != 0) throw new IllegalStateException(name + " failed with exit code " + result);
    }
}
