package com.harness.agent;

import com.harness.agent.event.AgentEvent;
import com.harness.agent.property.AgentProperty;
import com.harness.agent.tool.adapter.SpringAiToolCallbackAdapter;
import com.harness.context.compact.Compactor;
import com.harness.model.conversation.Conversation;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.TodoStore;
import com.harness.tooling.ToolRegistry;
import com.harness.tooling.guard.RepeatedCallGuard;
import com.harness.tooling.impl.SubAgentTool;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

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

    /**
     * Список типов агентов передаётся один раз за разговор.
     */
    private boolean agentsListed;


    private Agent(Builder builder) {
        this.chatModel = builder.chatModel;
        this.publisher = builder.publisher;
        this.agentProperties = builder.properties;
        this.compactor = builder.compactor;
        this.toolRegistry = Objects.requireNonNull(builder.tools, "tools");
        this.springAiToolAdapter = new SpringAiToolCallbackAdapter(toolRegistry);
        this.conversation = new Conversation(Objects.requireNonNull(builder.systemPrompt, "systemPrompt"));
        this.todos = Objects.requireNonNull(builder.todos, "todos");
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
        return run(userMessage, text -> { });
    }

    /** Тот же ход, но текст модели отдаётся кусочками, по мере генерации. Ответ всё равно возвращается. */
    public String run(String userMessage, Consumer<String> onText) {
        Instant startTime = Instant.now();
        compactor.autoCompact(conversation);
        conversation.addUserMessage(userMessage);
        if (isMain()) {
            if (!agentsListed && toolRegistry.tools().stream()
                    .anyMatch(tool -> tool.name().equals(SubAgentTool.NAME))) {
                conversation.addSystemReminder(SubAgentTool.LISTING_REMINDER);
                agentsListed = true;
            }
            todos.reminderAfterUserMessage().ifPresent(conversation::addSystemReminder);
            publisher.publishEvent(new AgentEvent.TurnStarted(userMessage));
        }
        contextChanged("реплика человека");
        RepeatedCallGuard repeatedCallGuard = new RepeatedCallGuard();
        for (int iteration = 1; iteration <= agentProperties.maxTurns(); iteration++) {
            compactor.microCompact(conversation);
            AssistantMessage assistantMessage = askModel(onText);
            publisher.publishEvent(new AgentEvent.AgentSpoke(assistantMessage.getText()));
            contextChanged("ответ модели");
            if (!assistantMessage.hasToolCalls()) {
                if (isMain()) {
                    publisher.publishEvent(new AgentEvent.TurnFinished(Duration.between(startTime, Instant.now()), iteration));
                }
                return assistantMessage.getText();
            }
            executeAll(repeatedCallGuard, assistantMessage);

            contextChanged("ответы инструментов");
        }
        if (isMain()) {
            publisher.publishEvent(new AgentEvent.TurnLimitReached(agentProperties.maxTurns()));
            publisher.publishEvent(new AgentEvent.TurnFinished(Duration.between(startTime, Instant.now()), agentProperties.maxTurns()));
        }
        return "Достигнут предел в %d итераций — задача не завершена.".formatted(agentProperties.maxTurns());

    }

    /**
     * Запрос потоком: текст приходит кусочками, вызовы инструментов — готовыми, одним куском.
     * Текст склеиваем, вызовы собираем, счёт токенов берём из последнего куска.
     */
    private AssistantMessage askModel(Consumer<String> onText) {
        Prompt prompt = Prompt.builder()
                .messages(conversation.toPromptMessages())
                .chatOptions(toolOptions())
                .build();
        StringBuilder text = new StringBuilder();
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        @Nullable Usage usage = null;
        for (ChatResponse chunk : chatModel.stream(prompt).toIterable()) {
            Generation generation = chunk.getResult();
            if (generation != null) {
                AssistantMessage part = generation.getOutput();
                String piece = part.getText();
                if (piece != null && !piece.isEmpty()) {
                    text.append(piece);
                    onText.accept(piece);
                }
                toolCalls.addAll(part.getToolCalls());
            }
            if (hasUsage(chunk)) {
                usage = chunk.getMetadata().getUsage();
            }
        }
        // Текст кончился — переводим строку, иначе следующая строка монитора приклеится к ответу.
        if (!text.isEmpty()) {
            onText.accept(System.lineSeparator());
        }
        AssistantMessage answer = AssistantMessage.builder().content(text.toString()).toolCalls(toolCalls).build();
        conversation.addAssistantMessage(answer);
        if (usage != null) {
            conversation.countedByModel(usage);
        }
        return answer;
    }

    /** Промежуточные куски приходят с нулями: расход провайдер сообщает один раз, в последнем. */
    private static boolean hasUsage(ChatResponse chunk) {
        Integer total = chunk.getMetadata().getUsage().getTotalTokens();
        return total != null && total > 0;
    }

    private void contextChanged(String cause) {
        if (isMain()) {
            publisher.publishEvent(new AgentEvent.ContextChanged(cause));
        }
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
        } else if (isMain()) {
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

    public void clear() {
        conversation.clear();
        todos.replace(List.of());
        agentsListed = false;
    }


    public static final class Builder {

        private final ChatModel chatModel;
        private final ApplicationEventPublisher publisher;
        private final AgentProperty properties;
        private final Compactor compactor;

        private @Nullable ToolRegistry tools;
        private @Nullable String systemPrompt;
        private @Nullable TodoStore todos;
        private @Nullable String agentId;

        public Builder(ChatModel chatModel, ApplicationEventPublisher publisher, AgentProperty properties, Compactor compactor) {
            this.chatModel = chatModel;
            this.publisher = publisher;
            this.properties = properties;
            this.compactor = compactor;
        }

        public Builder tools(ToolRegistry tools) {
            this.tools = tools;
            return this;
        }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        public Builder todos(TodoStore todos) {
            this.todos = todos;
            return this;
        }

        /**
         * Номер есть только у субагента: главного отличает как раз то, что номера у него нет.
         */
        public Builder agentId(String agentId) {
            this.agentId = agentId;
            return this;
        }

        public Agent build() {
            return new Agent(this);
        }
    }
}
