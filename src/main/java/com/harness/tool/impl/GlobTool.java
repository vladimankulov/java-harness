package com.harness.tool.impl;

import com.harness.permission.PathInspector;
import com.harness.permission.PermissionDecision;
import com.harness.tool.Tool;
import com.harness.tool.ToolContext;
import com.harness.tool.ToolResult;
import com.harness.tool.WorkspaceGuard;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Component
public class GlobTool implements Tool<GlobTool.Input> {

    private final WorkspaceGuard workspaceGuard;

    public static final int MAX_RESULTS = 100;

    public GlobTool(WorkspaceGuard workspaceGuard) {
        this.workspaceGuard = workspaceGuard;
    }

    @Override
    public String name() {
        return "Glob";
    }

    @Override
    public String description() {
        return """
                Finds files by name pattern. Use this when you know what a file is called
                but not where it is.
                
                Usage:
                - Supports patterns like "**/*.java" or "**/Tool*.java"
                - Returns paths relative to the project root, most recently modified first
                - Returns at most %d results
                """.formatted(MAX_RESULTS);
    }

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }


    /**
     * Поиск читает каталог: PermissionEvaluator вызывает Tool, Tool выбирает файловую проверку чтения.
     * В ОРИГИНАЛЕ поиск ещё и прячет запрещённые файлы: шаблоны из запретов Read передаются
     * поиску как список исключений, и модель не видит ни имён, ни строк из таких файлов.
     * У нас проверяется только каталог, в котором ищем.
     */
    @Override
    public PermissionDecision checkPermissions(Input input, ToolContext context) {
        return PathInspector.checkRead(workspaceGuard, searchPath(input), context.permissions());
    }

    /** Если path не задан, ищем от корня проекта. */
    private static String searchPath(Input input) {
        return input.path() == null ? "." : input.path();


    }

    @Override
    public ToolResult call(Input input, ToolContext toolContext) {
        if (input.pattern() == null || input.pattern().isBlank()) {
            return ToolResult.error("не указан шаблон поиска");
        }
        Path root;
        try {
            root = input.path() == null ? workspaceGuard.root() : workspaceGuard.resolve(input.path());
        } catch (WorkspaceGuard.WorkspaceViolationException e) {
            return ToolResult.error(e.getMessage());
        }
        if (!Files.isDirectory(root)) {
            return ToolResult.error("папка не найдена: " + input.path());
        }
        PathMatcher matcher;
        try {
            matcher = matcherFor(input.pattern());
        } catch (IllegalArgumentException e) {
            return ToolResult.error("непонятный шаблон '%s': %s".formatted(input.pattern(), e.getMessage()));
        }
        List<Path> found;
        try (Stream<Path> walk = Files.walk(root)) {
            found = walk.filter(Files::isRegularFile)
                    .filter(path -> !Ignored.contains(root, path))
                    .filter(path -> matcher.matches(root.relativize(path)))
                    .sorted(Comparator.comparing(GlobTool::modifiedAt).reversed())
                    .limit(MAX_RESULTS + 1)
                    .toList();
        } catch (IOException e) {
            return ToolResult.error("не удалось обойти папку: " + e.getMessage());
        }
        if (found.isEmpty()) {
            return ToolResult.ok("ничего не найдено по шаблону " + input.pattern());
        }

        StringBuilder out = new StringBuilder();
        found.stream().limit(MAX_RESULTS).forEach(path -> out.append(workspaceGuard.relativize(path)).append('\n'));
        if (found.size() > MAX_RESULTS) {
            out.append("… показаны первые %d совпадений, уточни шаблон".formatted(MAX_RESULTS));
        }
        return ToolResult.ok(out.toString());

    }


    private static long modifiedAt(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * {@code PathMatcher} из JDK требует для {@code **}{@code /} хотя бы одну папку: файл в корне
     * поиска шаблоном {@code **}{@code /*.java} не находится, а {@code demo/**}{@code /*.java} не видит
     * файлов прямо в {@code demo}. Модель же пишет {@code **}{@code /} в смысле «ноль или больше папок»,
     * как в оригинале, — поэтому проверяем заодно все варианты, где такие куски выброшены.
     */
     static PathMatcher matcherFor(String pattern) {
        List<PathMatcher> variants = withoutDoubleStars(pattern).stream()
                .map(variant -> FileSystems.getDefault().getPathMatcher("glob:" + variant))
                .toList();
        return path -> variants.stream().anyMatch(matcher -> matcher.matches(path));
    }

    /** Шаблон как написан и все его варианты без отдельных кусков {@code **}{@code /}. */
    private static List<String> withoutDoubleStars(String pattern) {
        return withoutDoubleStars(pattern, 0).stream().distinct().toList();
    }

    private static List<String> withoutDoubleStars(String pattern, int from) {
        int at = pattern.indexOf("**/", from);
        while (at > 0 && pattern.charAt(at - 1) != '/') {
            at = pattern.indexOf("**/", at + 1);
        }
        if (at < 0) {
            return List.of(pattern);
        }
        List<String> variants = new ArrayList<>(withoutDoubleStars(pattern, at + 3));
        variants.addAll(withoutDoubleStars(pattern.substring(0, at) + pattern.substring(at + 3), at));
        return variants;
    }

    @Override
    public String renderToolUseMessage(Input input) {
        return input.pattern() == null ? tag() : tag() + " " + input.pattern();
    }

    // Так выглядит вызов от модели:
//   {"pattern": "**/ToolRegistry*"}
//   {"pattern": "*.java", "path": "src/main/java"}
    public record Input(
            @ToolParam(description = "Glob pattern, for example **/*.java or **/Tool*.java")
            String pattern,

            @Nullable @ToolParam(required = false, description = "Directory to search in, defaults to project root")
            String path) {
    }
}
