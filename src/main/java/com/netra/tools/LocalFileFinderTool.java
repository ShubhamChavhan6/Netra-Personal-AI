package com.netra.tools;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.P;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * LocalFileFinderTool — NETRA's file system navigator.
 *
 * Uses Java NIO Files.walkFileTree() bounded to MAX_DEPTH levels within the
 * user's home directory. Avoids hanging I/O and Windows junction point
 * AccessDeniedExceptions by skipping hidden folders (.git, AppData, node_modules)
 * at directory pre-visit, handling visit failures gracefully, and capping results.
 *
 * Safety: restricted entirely to the user home dir. Cannot traverse
 * system paths, external drives, or hidden directories.
 */
public class LocalFileFinderTool {

    private static final Logger log = LoggerFactory.getLogger(LocalFileFinderTool.class);

    /** Max depth into the home directory tree to recurse. */
    private static final int MAX_DEPTH = 5;

    /** Cap on number of results returned to the LLM. */
    private static final int MAX_RESULTS = 20;

    /**
     * Searches the user's home directory for files matching the keyword.
     *
     * @param keyword  The file name, extension, or partial path to search for.
     * @return         Newline-separated list of absolute paths found, or a
     *                 descriptive message if nothing is located.
     */
    @Tool("Searches the user's home directory for files or folders matching a keyword. "
            + "Use this when the user asks to 'find', 'locate', or 'where is' a specific file.")
    public String findFile(@P("The file name, extension, or keyword to search for") String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return "Please specify a file name or keyword to search for.";
        }
        Path homeDir = Path.of(System.getProperty("user.home"));
        log.info("[LocalFileFinderTool] Searching '{}' in {} (depth ≤ {})", keyword, homeDir, MAX_DEPTH);

        List<String> matches = new ArrayList<>();
        String lowerKeyword = keyword.trim().toLowerCase();

        try {
            Files.walkFileTree(homeDir, EnumSet.noneOf(FileVisitOption.class), MAX_DEPTH, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(homeDir) && isExcluded(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (matches.size() >= MAX_RESULTS) {
                        return FileVisitResult.TERMINATE;
                    }
                    if (dir.getFileName() != null && dir.getFileName().toString().toLowerCase().contains(lowerKeyword)) {
                        matches.add(dir.toAbsolutePath().toString());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (matches.size() >= MAX_RESULTS) {
                        return FileVisitResult.TERMINATE;
                    }
                    if (file.getFileName() != null && file.getFileName().toString().toLowerCase().contains(lowerKeyword)) {
                        matches.add(file.toAbsolutePath().toString());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    // Gracefully skip junction points, locked files, and access-denied directories
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (Exception e) {
            log.error("[LocalFileFinderTool] Walk failed: {}", e.getMessage());
            return "ERROR: File search failed — " + e.getMessage();
        }

        if (matches.isEmpty()) {
            return String.format("No files matching '%s' were found in %s (searched %d levels deep).",
                    keyword, homeDir, MAX_DEPTH);
        }

        log.info("[LocalFileFinderTool] Found {} match(es) for '{}'.", matches.size(), keyword);
        return "Found " + matches.size() + " result(s):\n" + String.join("\n", matches);
    }

    /**
     * Returns true for directories that should be skipped entirely during
     * the walk (hidden folders, package caches, build artefacts, etc.).
     */
    private boolean isExcluded(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        if (name.startsWith(".")) return true;          // Hidden files/dirs
        return switch (name.toLowerCase()) {
            case "node_modules", "target", "build", ".git",
                 "appdata", "application data", "local settings",
                 "__pycache__", ".gradle", ".m2" -> true;
            default -> false;
        };
    }
}
