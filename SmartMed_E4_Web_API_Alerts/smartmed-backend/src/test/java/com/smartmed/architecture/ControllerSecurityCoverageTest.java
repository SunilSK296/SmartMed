package com.smartmed.architecture;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * NFR-15: "deny unauthorised inventory operations". Static guard: every REST endpoint must carry an explicit
 * {@code @PreAuthorize} (on the method or on the controller class); the only public endpoint is {@code POST /auth/login}.
 * Anything added later without an authorisation rule fails the build instead of silently relying on the default.
 */
class ControllerSecurityCoverageTest {

    private static final Path CONTROLLERS = Path.of("src/main/java/com/smartmed/engine/web/controller");
    private static final List<String> MAPPINGS = List.of("@GetMapping", "@PostMapping", "@PutMapping", "@DeleteMapping", "@PatchMapping");

    @Test void everyEndpointDeclaresItsAuthorisationRule() throws IOException {
        List<String> unprotected = new ArrayList<>();
        int endpoints = 0;
        try (Stream<Path> files = Files.walk(CONTROLLERS)) {
            for (Path p : files.filter(f -> f.toString().endsWith("Controller.java")).toList()) {
                List<String> lines = Files.readAllLines(p);
                boolean classLevel = false;
                for (String l : lines) {                                   // class-level rule = before "public class"
                    if (l.contains("public class")) break;
                    if (l.contains("@PreAuthorize")) classLevel = true;
                }
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (MAPPINGS.stream().noneMatch(line::startsWith)) continue;
                    endpoints++;
                    boolean methodLevel = false;
                    for (int k = Math.max(0, i - 3); k <= Math.min(lines.size() - 1, i + 3); k++) {
                        if (lines.get(k).contains("@PreAuthorize")) methodLevel = true;
                    }
                    boolean publicLogin = p.getFileName().toString().equals("AuthController.java") && line.contains("\"/login\"");
                    if (!classLevel && !methodLevel && !publicLogin) {
                        unprotected.add(p.getFileName() + ": " + line);
                    }
                }
            }
        }
        assertTrue(endpoints >= 60, "scanned only " + endpoints + " endpoints - is the path right?");
        assertTrue(unprotected.isEmpty(), "endpoints without @PreAuthorize: " + unprotected);
    }
}
