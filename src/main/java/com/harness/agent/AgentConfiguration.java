package com.harness.agent;

import com.harness.agent.property.AgentProperty;
import com.harness.context.Compactor;
import com.harness.context.ContextManager;
import com.harness.context.compact.Compactor;
import com.harness.tooling.TodoStore;
import com.harness.tooling.ToolRegistry;
import com.harness.tool.TodoStore;
import com.harness.tool.ToolRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;

@Configuration
public class AgentConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    public Agent.Builder agentBuilder(ChatModel chatModel, ApplicationEventPublisher publisher,
                                      AgentProperties properties, Compactor compactor) {
        return new Agent.Builder(chatModel, publisher, properties, compactor);
    }

    @Bean
    @Primary
    public Agent agent(Agent.Builder agentBuilder, ToolRegistry toolRegistry, ContextManager contextManager, TodoStore todos) {
        return agentBuilder
                .tools(toolRegistry)
                .systemPrompt(contextManager.systemPrompt())
                .todos(todos)
                .build();
    }
}
