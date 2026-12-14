package com.harness.cli;

import com.harness.cli.CommandResult.Text;
import com.harness.tooling.Tool;
import com.harness.tooling.ToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * {@code /tools} — чем агент располагает и кто из инструментов меняет проект.
 */
@Component
class ToolsCommand implements SlashCommand {

    private final ToolRegistry tools;

    ToolsCommand(ToolRegistry tools) {
        this.tools = tools;
    }

    @Override
    public String name() {
        return "tools";
    }

    @Override
    public String description() {
        return "показать инструменты агента";
    }

    @Override
    public CommandResult call(String args) {
        List<Tool<?>> available = tools.tools();
        String list = available.stream()
                .map(tool -> "  %-10s %s".formatted(tool.name(), tool.isReadOnly() ? "не меняет проект" : "МЕНЯЕТ ПРОЕКТ"))
                .collect(Collectors.joining("\n"));
        return new Text("""
                Инструментов: %d
                %s""".formatted(available.size(), list));
    }
}
