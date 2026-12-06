package com.harness.tooling.guard;

import com.harness.agent.event.AgentEvent;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.ToolRegistry;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.context.ApplicationEventPublisher;

public class RepeatedCallGuard {

    public static final String BLOCK_NOTICE = """
            """;
    public final int LIMIT = 3;

    private static final String REFUSAL = """
            Your last tool call was blocked and not executed.
            %s %s
            Last result: %s
            Do not send this call tool again. Your next tool call must be differ from it in a tool name or arguments.
            If no different call can help, answer the user without calling the tool.
            """;

    private record Call(String name, String arguments) {

    }

    private Call lastCall = null;
    private int callCount;
    private ToolResult lastResult = null;

    public ToolResult execute(ToolRegistry registry, AssistantMessage.ToolCall toolCall, ApplicationEventPublisher publisher) {
        Call call = new Call(toolCall.name(), toolCall.arguments());

        if (!lastCall.equals(call)) {
            callCount = 0;
            lastCall = call;
        }
        callCount += 1;
        if (isBlocked()) {
            publisher.publishEvent(new AgentEvent.RepeatedCallBlocked(lastCall.name, LIMIT));
            return ToolResult.error(REFUSAL.formatted(lastCall.name, lastCall.arguments, lastResult.content()));
        }
        lastResult = registry.execute(toolCall.name(), toolCall.arguments());
        return lastResult;
    }

    public boolean isBlocked() {
        return callCount > LIMIT;
    }
}
