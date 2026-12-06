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
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class Agent {


    private final ApplicationEventPublisher publisher;

    private final TodoStore todos;
    private final Compactor compactor;
    static final String BLOCK_NOTICE = """
            TOOL CALL BLOCKED — HARD RESTRICTION

            The previous tool call was blocked. This operation and all previously failed approaches are strictly forbidden.

            You MUST NOT retry any blocked or previously failed operation, including with identical, equivalent, or superficially modified arguments.

            You MAY continue the original task ONLY if you can identify a genuinely different, untried approach that could make meaningful progress.

            If no such approach exists, you MUST STOP immediately and clearly explain to the user why the task cannot be completed and what is blocking you.

            Under no circumstances attempt a blocked operation again.
            """;
    private final Conversation conversation;
    private final ToolRegistry toolRegistry;
    private final AgentProperty agentProperties;
    private final SpringAiToolCallbackAdapter springAiToolAdapter;
    private final RepeatedCallGuard repeatedCallGuard = new RepeatedCallGuard();


    public Agent(ChatModel chatModel, ApplicationEventPublisher publisher, ToolRegistry toolRegistry, SpringAiToolCallbackAdapter springAiToolAdapter, AgentProperty agentProperties, ContextManager contextManager, TodoStore todos, Compactor compactor) {
        this.chatModel = chatModel;
        this.publisher = publisher;
        this.toolRegistry = toolRegistry;
        this.springAiToolAdapter = springAiToolAdapter;
        this.agentProperties = agentProperties;
        this.conversation = new Conversation(contextManager.systemPrompt());
        this.todos = todos;
        this.compactor = compactor;
    }

    public Conversation conversation() {
        return conversation;
    }

    private final ChatModel chatModel;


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
            executeAll(assistantMessage);

            contextChanged("ответы инструментов");
        }
        publisher.publishEvent(new AgentEvent.TurnLimitReached(agentProperties.maxTurns()));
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

    private void executeAll(AssistantMessage assistantMessage) {
        List<ToolResponseMessage.ToolResponse> toolResponses = new ArrayList<>();
        boolean anyBlocked = false;
        for (AssistantMessage.ToolCall toolCall : assistantMessage.getToolCalls()) {
            ToolResult toolResult = repeatedCallGuard.execute(toolRegistry,toolCall,publisher);
            anyBlocked |= repeatedCallGuard.isBlocked();
            todos.countToolResult(toolCall.arguments(), toolResult);
            toolResponses.add(new ToolResponseMessage.ToolResponse(toolCall.id(), toolCall.name(), toolResult.content()));
        }
        conversation.addToolResponses(ToolResponseMessage.builder().responses(toolResponses).build());
        if(anyBlocked){
            conversation.addUserMessage(BLOCK_NOTICE);
        }else {
            todos.reminderAfterToolResults().ifPresent(conversation::addSystemReminder);
        }

        return ToolResponseMessage.builder().responses(toolResponses).build();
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
}
