package com.harness.agent;

import com.harness.agent.property.AgentProperty;
import com.harness.context.ContextManager;
import com.harness.context.compact.Compactor;
import com.harness.tooling.TodoStore;
import com.harness.tooling.ToolRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

@Configuration
public class AgentConfiguration {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    public Agent.Builder agentBuilder(Compactor compactor, ChatModel chatModel, AgentProperty agentProperties, ApplicationEventPublisher publisher) {
        return new Agent.Builder(compactor, chatModel, agentProperties, publisher);
    }

    @Bean
    public Agent agent(Agent.Builder agentBuilder, ToolRegistry toolRegistry, ContextManager contextManager, TodoStore todoStore) {
        return agentBuilder
                .toolRegistry(toolRegistry)
                .todoStore(todoStore)
                .contextManager(contextManager)
                .build();
    }
}
