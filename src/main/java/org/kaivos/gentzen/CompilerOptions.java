package org.kaivos.gentzen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CompilerOptions {
    private final Set<CompilerFlag> flags = new HashSet<>();
    private final List<Path> searchPaths = new ArrayList<>();

    public void addFlag(CompilerFlag flag) {
        flags.add(flag);
    }

    public void removeFlag(CompilerFlag flag) {
        flags.remove(flag);
    }

    public boolean hasFlag(CompilerFlag flag) {
        return flags.contains(flag);
    }

    public void addSearchPath(Path path, Path... paths) {
        searchPaths.add(path);
        for (var p : paths) {
            searchPaths.add(p);
        }
    }

    public List<Path> getSearchPaths() {
        return searchPaths;
    }
}
