package org.kaivos.gentzen;

import static java.util.stream.Collectors.joining;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import org.kaivos.gentzen.Namespace.MetaNamespace;

public class Main {
    private static void printHelp(int status) {
        var stream = status == 0 ? System.out : System.err;
        stream.println("Usage: jgentzen [options] file");
        stream.println("Available options:");
        stream.println("--library-path PATHS, -L PATHS    set the library search path to be the colon-separated string PATHS");
        stream.println("--no-positivity-check             disable the positivity check of type aliases");
        System.exit(status);
    }
    private static void parseOptions(Deque<String> args, CompilerOptions options) {
        try {
            while (!args.isEmpty()) {
                switch (args.peek()) {
                    case "--help", "-h" -> {
                        args.pop();
                        printHelp(0);
                    }
                    case "--library-path", "-L" -> {
                        args.pop();
                        var paths = args.pop().split(":");
                        for (var path : paths) {
                            options.addSearchPath(Path.of(path));
                        }
                    }
                    case "--no-positivity-check" -> {
                        args.pop();
                        options.addFlag(CompilerFlag.NO_POSITIVITY_CHECK);
                    }
                    default -> {
                        return;
                    }
                }
            }
        } catch (NoSuchElementException ex) {
            printHelp(1);
        }
    }
    public static void main(String[] args) throws IOException {
        var metaNamespace = new MetaNamespace();
        var argsDeque = new ArrayDeque<>(List.of(args));
        parseOptions(argsDeque, metaNamespace.getCompilerOptions());
        if (argsDeque.size() == 1) {
            loadTest(metaNamespace, argsDeque.pop()).map(Utils::formatScheme).ifPresent(System.out::println);
        } else {
            metaNamespace.getCompilerOptions().addSearchPath(Path.of("lib"), Path.of("tests"));
            Files
                .list(Path.of("./tests"))
                .map(p -> p.getName(p.getNameCount()-1))
                .map(Path::toString)
                .map(s -> s.replaceFirst("\\..*", ""))
                .forEach(testCase -> {
                    System.out.println("Compiling " + testCase + "...");
                    loadTest(metaNamespace, testCase.toString()).ifPresent(scheme -> {
                        var outPath = Path.of("./tests-out").resolve(testCase + ".ss");
                        try {
                            Files.writeString(outPath, Utils.formatScheme(scheme));
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    });
                });
        }
    }

    private static Optional<String> loadTest(MetaNamespace metaNamespace, String name) {
        Namespace namespace = metaNamespace.getNamespace(name);
        if (namespace.loadFile(name)) {
            var list = namespace.toScheme();
            list.addFirst("""
                (library (gentzen)
                  (export list-head)
                  (import (rnrs))

                  (define list-head
                    (lambda (ls n)
                      (if (= n 0)
                          '()
                          (cons (car ls) (list-head (cdr ls) (- n 1)))))))
                """.stripIndent());
            list.add("(import (" + name + "))");
            list.add("(call/cc (lambda (c) (g/main 'iosys c)))");
            return Optional.of(list.stream().collect(joining("\n")));
        } else {
            return Optional.empty();
        }
    }
}
