package com.smartmed.architecture;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * NFR-07/08: the OS and DAA engine cores are leaf modules - framework-free, independent of each other and of every
 * other SmartMed package - so they can be tested (and replaced) independently. Nothing outside the web layer may
 * depend on the web layer. Verified by scanning the import statements of the real source tree.
 */
class ModuleDependencyTest {

    private static final Path ROOT = Path.of("src/main/java/com/smartmed");
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(static\\s+)?([\\w.]+);", Pattern.MULTILINE);

    private static List<String> importsOf(String pkgDir) throws IOException {
        List<String> out = new ArrayList<>();
        try (Stream<Path> files = Files.walk(ROOT.resolve(pkgDir))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = IMPORT.matcher(Files.readString(p));
                while (m.find()) {
                    out.add(p.getFileName() + " -> " + m.group(2));
                }
            }
        }
        return out;
    }

    @Test void osEngineCoreDependsOnNothingButTheJdk() throws IOException {
        List<String> bad = importsOf("engine/os").stream()
                .filter(i -> i.contains("-> com.smartmed.") && !i.contains("-> com.smartmed.engine.os."))
                .toList();
        assertTrue(bad.isEmpty(), "E1 must not depend on other modules: " + bad);
        assertTrue(importsOf("engine/os").stream().noneMatch(i -> i.contains("-> org.springframework")
                || i.contains("-> jakarta.") || i.contains("-> com.mongodb")), "E1 must be framework-free");
    }

    @Test void daaEngineCoreDependsOnNothingButTheJdk() throws IOException {
        List<String> bad = importsOf("engine/daa").stream()
                .filter(i -> i.contains("-> com.smartmed.") && !i.contains("-> com.smartmed.engine.daa."))
                .toList();
        assertTrue(bad.isEmpty(), "E2 must not depend on other modules: " + bad);
        assertTrue(importsOf("engine/daa").stream().noneMatch(i -> i.contains("-> org.springframework")
                || i.contains("-> jakarta.") || i.contains("-> com.mongodb")), "E2 must be framework-free");
    }

    @Test void theHeapDoesNotUseJavaPriorityQueue() throws IOException {
        try (Stream<Path> files = Files.walk(ROOT.resolve("engine/daa"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = Files.readString(p).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
                assertFalse(code.contains("PriorityQueue"), p + " must not use java.util.PriorityQueue (comments are ignored)");
            }
        }
    }

    @Test void nothingOutsideTheWebLayerDependsOnTheWebLayer() throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(ROOT)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String rel = ROOT.relativize(p).toString().replace('\\', '/');
                if (rel.startsWith("engine/web/")) {
                    continue;
                }
                Matcher m = IMPORT.matcher(Files.readString(p));
                while (m.find()) {
                    if (m.group(2).startsWith("com.smartmed.engine.web.dto.") || m.group(2).startsWith("com.smartmed.engine.web.controller.")) {
                        offenders.add(rel + " -> " + m.group(2));
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "DTOs/controllers are the top layer: " + offenders);
    }

    @Test void osAndDaaEnginesAreIndependentOfEachOther() throws IOException {
        assertTrue(importsOf("engine/os").stream().noneMatch(i -> i.contains("com.smartmed.engine.daa")));
        assertTrue(importsOf("engine/daa").stream().noneMatch(i -> i.contains("com.smartmed.engine.os")));
    }
}
