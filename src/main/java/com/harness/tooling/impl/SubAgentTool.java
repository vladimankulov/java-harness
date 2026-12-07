package com.harness.tooling.impl;

import com.harness.agent.Agent;
import com.harness.agent.SubAgentFactory;
import com.harness.model.tooling.ToolContext;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class SubAgentTool implements Tool<SubAgentTool.Input> {
    private static final String AGENT_REPORT = """
            """;

    private final SubAgentFactory subAgentFactory;

    public SubAgentTool(SubAgentFactory subAgentFactory) {
        this.subAgentFactory = subAgentFactory;
    }

    @Override
    public String name() {
        return "Task";
    }

    @Override
    public String description() {
        return "";
    }

    @Override
    public Class<SubAgentTool.Input> inputType() {
        return SubAgentTool.Input.class;
    }

    @Override
    public ToolResult call(SubAgentTool.Input input, ToolContext context) {
        if (!StringUtils.hasText(input.prompt)) {
            return ToolResult.error("prompt for sub agent cannot be null or empty");
        }

        Agent subAgent = subAgentFactory.create();

        String report = subAgent.run(input.prompt);
        return ToolResult.ok(report + "\n\n" + AGENT_REPORT);
    }

    public record Input(
            @ToolParam(description = "The task for the agent to perform") String prompt,
            @ToolParam(description = "A short 3-5 word description of the task") String description
    ) {
    }
}
