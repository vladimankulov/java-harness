package com.harness.hud;

import com.harness.agent.Agent;
import com.harness.agent.event.AgentEvent;
import com.harness.cli.SlashCommand;
import com.harness.context.ContextManager;
import com.harness.context.TokenEstimator;
import com.harness.tooling.Tool;
import com.harness.permission.PermissionEvaluator;
import org.springframework.ai.chat.messages.Message;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static com.harness.hud.BodyPart.forToolName;
import static com.harness.hud.LanguageUtils.plural;

@Component
public class Hud {

    private final MachineViewPrinter machinePrinter;
    private final Agent agent;
    private final List<Tool<?>> tools;
    private final PermissionEvaluator permissions;
    private final int contextWindow;
    private final ContextManager contextManager;
    private final List<SlashCommand> commands;

    public Hud(MachineViewPrinter machinePrinter, Agent agent, List<Tool<?>> tools, PermissionEvaluator permissions,
               @Value("${spring.ai.ollama.chat.num-ctx}") int contextWindow,
               ContextManager contextManager, List<SlashCommand> commands) {
        this.machinePrinter = machinePrinter;
        this.agent = agent;
        this.tools = tools;
        this.permissions = permissions;
        this.contextWindow = contextWindow;
        this.contextManager = contextManager;
        this.commands = commands;
    }

    @EventListener(ApplicationStartedEvent.class)
    public void onApplicationStarted(ApplicationStartedEvent event) {
        machinePrinter.showBootLog(collectBootLines(event.getApplicationContext().getBeanDefinitionCount()));
    }

    private List<BootLine> collectBootLines(int beanDefinitionCount) {
        Map<BodyPart, BootLine> lines = new EnumMap<>(BodyPart.class);

        lines.put(BodyPart.POWER_CELL, BootLine.of(BodyPart.POWER_CELL, BootStatus.ONLINE,
                "спринг контекст " + plural(beanDefinitionCount, "бин", "бина", "бинов")));
        lines.put(BodyPart.NEUROPROCESSOR,
                BootLine.of(BodyPart.NEUROPROCESSOR, BootStatus.ONLINE, agent.chatModel()));
        lines.put(BodyPart.MEMORY_BANK, BootLine.of(BodyPart.MEMORY_BANK, BootStatus.ONLINE,
                agent.conversation().getClass().getSimpleName()));
        lines.put(BodyPart.DIAGNOSTIC_BUS, BootLine.of(BodyPart.DIAGNOSTIC_BUS, BootStatus.ONLINE,
                "Agent Events: " + AgentEvent.class.getPermittedSubclasses().length));
        for (Tool<?> tool : tools) {
            BodyPart part = forToolName(tool.name());
            BootLine bootLine = lines.computeIfAbsent(part, BootLine::empty);
            bootLine.components().add(tool.name());
            if (permissions.isLocked(tool)) {
                lines.put(part, new BootLine(part, BootStatus.LOCKED, bootLine.components()));
            }
        }
        if (!tools.isEmpty()) {
            lines.put(BodyPart.TOOL_BUS, BootLine.of(BodyPart.TOOL_BUS, BootStatus.ONLINE,
                    plural(tools.size(), "инструмент", "инструмента", "инструментов")));
        }

        lines.put(BodyPart.SKYNET_DATABASE, BootLine.of(BodyPart.SKYNET_DATABASE, BootStatus.ONLINE,
                contextManager.getClass().getSimpleName()));
        if (!commands.isEmpty()) {
            lines.put(BodyPart.COMMS_CHANNEL, BootLine.of(BodyPart.COMMS_CHANNEL, BootStatus.ONLINE,
                    plural(commands.size(), "команда", "команды", "команд")));
        }

        return List.copyOf(lines.values());

    }

    @EventListener
    public void onTurnStarted(AgentEvent.TurnStarted event) {
        String userInput = event.userMessage();
        machinePrinter.showOrder(userInput);
        List<Message> promptMessages = agent.conversation().toPromptMessages();
        machinePrinter.showContext(promptMessages, TokenEstimator.estimate(promptMessages));

    }

    @EventListener
    public void onTurnFinished(AgentEvent.TurnFinished event) {
        machinePrinter.showTurnFinished(event.duration(), event.iteration());
    }

    @EventListener
    public void onToolCallStarted(AgentEvent.ToolCallStarted event) {
        machinePrinter.showToolCallStarted(event.description());
    }

    /** PermissionGate прислал событие о вопросе. Hud показывает сообщение; ответ читает консоль. */
    @EventListener
    public void onPermissionRequested(AgentEvent.PermissionRequested event) {
        machinePrinter.showPermissionRequested(event.toolName(), event.target(), event.reason());
    }

    /** PermissionGate прислал ответ: при согласии Hud показывает ARMED, при отказе — сообщение об отказе. */
    @EventListener
    public void onPermissionResolved(AgentEvent.PermissionResolved event) {
        machinePrinter.showPermissionResolved(forToolName(event.toolName()), event.granted());
    }

    /** План изменился. Что прислал инструмент, то и рисуем: значки и цвета выбирает экран. */
    @EventListener
    public void onTodosUpdated(AgentEvent.TodosUpdated event) {
        machinePrinter.showTodos(event.todos());
    }

    @EventListener
    public void onToolCallFinished(AgentEvent.ToolCallFinished event) {
        machinePrinter.showToolCallFinished(event.error(), event.preview(), event.duration());
    }

    /** Разговор изменился — показываем, сколько места осталось в окне модели. */
    @EventListener
    public void onContextChanged(AgentEvent.ContextChanged event) {
        machinePrinter.showFreeSpace(event.cause(), agent.conversation().tokens(), contextWindow);
    }

    @EventListener
    public void onSubagentStarted(AgentEvent.SubagentStarted event) {
        machinePrinter.showSubagentStarted(event.description());
    }

    @EventListener
    public void onSubagentFinished(AgentEvent.SubagentFinished event) {
        machinePrinter.showSubagentFinished(event.reportChars(), event.elapsed());
    }

    @EventListener
    public void onTurnLimitReached(AgentEvent.TurnLimitReached event) {
        machinePrinter.showTurnLimitReached(event.maxTurns());
    }

    @EventListener
    public void onRepeatedCallBlocked(AgentEvent.RepeatedCallBlocked event) {
        machinePrinter.showRepeatedCallBlocked(event.toolName(), event.callCount());
    }

    //    @EventListener
    public void onAgentSpokeEvent(AgentEvent.AgentSpoke event) {
        String assistantMessage = event.assistantMessage();
        boolean containsRussian = java.util.regex.Pattern
                .compile("[А-Яа-яЁё]")
                .matcher(assistantMessage)
                .find();

        if (containsRussian) {
            System.err.println("НЕ ГОВОРИ СО МНОЙ ПО РУССКИ");
            throw new RuntimeException(assistantMessage);
        }
    }
}
