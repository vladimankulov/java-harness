package com.harness.agent;

import com.harness.model.tooling.ToolContext;
import com.harness.tooling.TodoStore;
import com.harness.tooling.Tool;
import com.harness.tooling.ToolRegistry;
import com.harness.tooling.guard.FileStateGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SubAgentFactory {
    private final int contextWindow;
    private final ToolContext mainContext;
    private final ObjectProvider<ToolRegistry> toolRegistries;
    private final ObjectProvider<Agent.Builder> agentBuilders;

    public SubAgentFactory(@Value("${spring.ai.ollama.chat.num-ctx}") int contextWindow,
                           ToolContext toolContext,
                           ObjectProvider<ToolRegistry> toolRegistries,
                           ObjectProvider<Agent.Builder> agentBuilders) {
        this.contextWindow = contextWindow;
        this.mainContext = toolContext;
        this.toolRegistries = toolRegistries;
        this.agentBuilders = agentBuilders;
    }

    public Agent create() {
        TodoStore todoStore = new TodoStore(contextWindow);
        ToolContext context = new ToolContext(new FileStateGuard(), mainContext.orderKeeper(), todoStore);
        return agentBuilders.getIfAvailable()
                .toolRegistry(toolRegistries.getIfAvailable().subset(this::allowedForSubAgent, context))
                .agentId("subAgent " + System.currentTimeMillis())
                .build();
    }

    private boolean allowedForSubAgent(Tool<?> tool) {
        return tool.isReadOnly() && !tool.name().equals("Task") && !tool.name().equals("TodoWrite");
    }
}
