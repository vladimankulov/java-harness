package com.harness.agent;

import com.harness.agent.event.AgentEvent;
import com.harness.agent.property.AgentProperty;
import com.harness.agent.tool.adapter.SpringAiToolCallbackAdapter;
import com.harness.context.ContextManager;
import com.harness.context.compact.Compactor;
import com.harness.model.conversation.Conversation;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.TodoStore;
import com.harness.tooling.ToolRegistry;
import com.harness.tooling.guard.RepeatedCallGuard;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class Agent {

    private final TodoStore todos;
    private final Compactor compactor;
    private final ChatModel chatModel;
    private final Conversation conversation;
    private final ToolRegistry toolRegistry;
    private final AgentProperty agentProperties;
    private final ApplicationEventPublisher publisher;
    private final SpringAiToolCallbackAdapter springAiToolAdapter;

    private final @Nullable String agentId;

    private Agent(Builder builder) {
        this.chatModel = builder.chatModel;
        this.publisher = builder.publisher;
        this.toolRegistry = builder.toolRegistry;
        this.springAiToolAdapter = builder.springAiToolAdapter;
        this.agentProperties = builder.agentProperties;
        this.conversation = new Conversation(builder.systemPrompt);
        this.todos = builder.todos;
        this.compactor = builder.compactor;
        this.agentId = builder.agentId;
    }

    public Conversation conversation() {
        return conversation;
    }

    private boolean isMain() {
        return !StringUtils.hasText(this.agentId);
    }

    @Nullable
    public String chatModel() {
        return chatModel.getOptions().getModel();
    }

    public String run(String userMessage) {
        Instant startTime = Instant.now();
        compactor.autoCompact(conversation);
        conversation.addUserMessage(userMessage);
        todos.reminderAfterUserMessage().ifPresent(conversation::addSystemReminder);

        publisher.publishEvent(new AgentEvent.TurnStarted(userMessage));
        contextChanged("реплика человека");
        RepeatedCallGuard repeatedCallGuard = new RepeatedCallGuard();
        for (int iteration = 1; iteration <= agentProperties.maxTurns(); iteration++) {
            compactor.microCompact(conversation);
            ChatResponse response = askModel();
            AssistantMessage assistantMessage = response.getResult().getOutput();
            conversation.addAssistantMessage(assistantMessage);
            conversation.countedByModel(response.getMetadata().getUsage());
            publisher.publishEvent(new AgentEvent.AgentSpoke(assistantMessage.getText()));
            contextChanged("ответ модели");
            if (!assistantMessage.hasToolCalls()) {
                publisher.publishEvent(new AgentEvent.TurnFinished(Duration.between(startTime, Instant.now()), iteration));
                return assistantMessage.getText();
            }
            executeAll(repeatedCallGuard, assistantMessage);

            contextChanged("ответы инструментов");
        }
        if (isMain()) {
            publisher.publishEvent(new AgentEvent.TurnLimitReached(agentProperties.maxTurns()));
        }


        publisher.publishEvent(new AgentEvent.TurnFinished(Duration.between(startTime, Instant.now()), agentProperties.maxTurns()));
        return "Достигнут предел в %d итераций — задача не завершена.".formatted(agentProperties.maxTurns());

    }

    private ChatResponse askModel() {
        Prompt prompt = Prompt.builder()
                .messages(conversation.toPromptMessages())
                .chatOptions(toolOptions())
                .build();

        return chatModel.call(prompt);
    }

    private void contextChanged(String cause) {
        publisher.publishEvent(new AgentEvent.ContextChanged(cause));
    }

    private void executeAll(RepeatedCallGuard repeatedCallGuard, AssistantMessage assistantMessage) {
        List<ToolResponseMessage.ToolResponse> toolResponses = new ArrayList<>();
        boolean anyBlocked = false;
        for (AssistantMessage.ToolCall toolCall : assistantMessage.getToolCalls()) {
            ToolResult toolResult = repeatedCallGuard.execute(toolRegistry, toolCall, publisher);
            anyBlocked |= repeatedCallGuard.isBlocked();
            todos.countToolResult(toolCall.arguments(), toolResult);
            toolResponses.add(new ToolResponseMessage.ToolResponse(toolCall.id(), toolCall.name(), toolResult.content()));
        }
        conversation.addToolResponses(ToolResponseMessage.builder().responses(toolResponses).build());
        if (anyBlocked) {
            conversation.addUserMessage(RepeatedCallGuard.BLOCK_NOTICE);
        } else {
            todos.reminderAfterToolResults().ifPresent(conversation::addSystemReminder);
        }
    }

    private ChatOptions toolOptions() {
        return chatModel
                .getOptions()
                .mutate()
                .combineWith(
                        ToolCallingChatOptions
                                .builder()
                                .toolCallbacks((springAiToolAdapter.tools()))
                )
                .build();
    }

    public static class Builder {
        public TodoStore todos;
        private String systemPrompt;
        private final Compactor compactor;
        private final ChatModel chatModel;
        private final AgentProperty agentProperties;
        private final ApplicationEventPublisher publisher;
        public SpringAiToolCallbackAdapter springAiToolAdapter;


        public Builder(Compactor compactor, ChatModel chatModel, AgentProperty agentProperties, ApplicationEventPublisher publisher) {
            this.compactor = compactor;
            this.chatModel = chatModel;
            this.publisher = publisher;
            this.agentProperties = agentProperties;
        }

        private ToolRegistry toolRegistry;
        private ContextManager contextManager;

        private @Nullable String agentId = null;

        public Builder toolRegistry(ToolRegistry toolRegistry) {
            this.toolRegistry = toolRegistry;
            return this;
        }

        public Builder todoStore(TodoStore todoStore) {
            this.todoStore = todoStore;
            return this;
        }

        public Builder contextManager(ContextManager contextManager) {
            this.contextManager = contextManager;
            this.systemPrompt = contextManager.systemPrompt();
            return this;
        }

        public Builder agentId(String agentId) {
            this.agentId = agentId;
            return this;
        }

        public Agent build() {
            return new Agent(this);
        }
    }
}
