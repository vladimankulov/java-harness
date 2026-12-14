package com.harness.tooling.guard;

import com.harness.agent.event.AgentEvent;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.ToolRegistry;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.context.ApplicationEventPublisher;

public class RepeatedCallGuard {

    public static final String BLOCK_NOTICE = """
            TOOL CALL BLOCKED — HARD RESTRICTION
            
            The previous tool call was blocked. This operation and all previously failed approaches are strictly forbidden.
            
            You MUST NOT retry any blocked or previously failed operation, including with identical, equivalent, or superficially modified arguments.
            
            You MAY continue the original task ONLY if you can identify a genuinely different, untried approach that could make meaningful progress.
            
            If no such approach exists, you MUST STOP immediately and clearly explain to the user why the task cannot be completed and what is blocking you.
            
            Under no circumstances attempt a blocked operation again.
            """;
    public final int LIMIT = 3;

    private static final String REFUSAL = """
            Your last tool call was blocked and NOT executed.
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

        if (!call.equals(lastCall)) {
            callCount = 0;
            lastCall = call;
        }
        callCount += 1;
        if (isBlocked()) {
            publisher.publishEvent(new AgentEvent.RepeatedCallBlocked(lastCall.name, callCount));
            return ToolResult.error(REFUSAL.formatted(toolCall.name(), toolCall.arguments(), lastResult.content()));
        }
        lastResult = registry.execute(toolCall.name(), toolCall.arguments());
        return lastResult;
    }

    public boolean isBlocked() {
        return callCount > LIMIT;
    }
}
