package com.harness.agent;


import com.harness.agent.event.AgentEvent;
import com.harness.agent.property.AgentProperty;
import com.harness.context.compact.Compactor;
import com.harness.model.tooling.ToolContext;
import com.harness.model.tooling.ToolResult;
import com.harness.tooling.TodoStore;
import com.harness.tooling.Tool;
import com.harness.tooling.ToolRegistry;
import com.harness.tooling.guard.FileStateGuard;
import com.harness.tooling.impl.SubAgentTool;
import fixtures.RecordingEventPublisher;
import fixtures.ScriptedChatModel;
import fixtures.TestPermissionConfig;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.List;

import static fixtures.TestAgents.agent;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Субагент — тот же {@link Agent}, только с {@code agentId}. Здесь проверяется, чем он отличается
 * от главного: молчит на мониторе, не получает напоминаний, а {@code Task} возвращает его отчёт.
 */
class SubagentTest {

    private final RecordingEventPublisher events = new RecordingEventPublisher();

    /**
     * Инструмент с именем {@code Task}: главному агенту важно только, есть ли он в реестре.
     */
    static class TaskStub implements Tool<String> {
        @Override
        public String name() {
            return SubAgentTool.NAME;
        }

        @Override
        public String description() {
            return "stub";
        }

        @Override
        public Class<String> inputType() {
            return String.class;
        }

        @Override
        public ToolResult call(String input, ToolContext context) {
            return ToolResult.ok("");
        }
    }

    private Agent subagent(ScriptedChatModel model) {
        TodoStore todos = new TodoStore(16_384);
        ToolRegistry registry = TestPermissionConfig.registry(List.of(), events, new FileStateGuard(), todos,
                TestPermissionConfig.permissive(), TestPermissionConfig.allowOnce());
        return scout(model, new AgentProperty(20, ".", true), registry, todos);
    }

    private Agent scout(ScriptedChatModel model, AgentProperty properties, ToolRegistry registry, TodoStore todos) {
        return new Agent.Builder(model, events, properties, new Compactor(model, events, 16_384))
                .tools(registry)
                .systemPrompt(SubAgentFactory.SUBAGENT_PROMPT)
                .todos(todos)
                .agentId("scout-1")
                .build();
    }

    private SubAgentFactory factory(ScriptedChatModel model) {
        ToolRegistry registry = TestPermissionConfig.registry(List.of(), events, new FileStateGuard(),
                TestPermissionConfig.permissive(), TestPermissionConfig.allowOnce());
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("toolRegistry", registry);
        beans.registerBeanDefinition("agentBuilder", new RootBeanDefinition(Agent.Builder.class,
                ConfigurableBeanFactory.SCOPE_PROTOTYPE,
                () -> new Agent.Builder(model, events, new AgentProperty(20, ".", true), new Compactor(model, events, 16_384))));
        return new SubAgentFactory(beans.getBeanProvider(Agent.Builder.class), beans.getBeanProvider(ToolRegistry.class),
                TestPermissionConfig.context(new FileStateGuard()), 16_384);
    }

    private static List<String> userTexts(List<Message> request) {
        return request.stream()
                .filter(message -> message.getMessageType() == MessageType.USER)
                .map(Message::getText)
                .toList();
    }

    @Test
    void subagentTurnIsSilentOnTheMonitor() {
        subagent(ScriptedChatModel.replyingWith("отчёт")).run("найди ключи");

        assertThat(events.events())
                .noneMatch(AgentEvent.TurnStarted.class::isInstance)
                .noneMatch(AgentEvent.TurnFinished.class::isInstance)
                .noneMatch(AgentEvent.ContextChanged.class::isInstance);
    }

    /**
     * Предел разведчика — не конец миссии: главный агент получит отчёт о пределе и продолжит.
     */
    @Test
    void subagentLimitDoesNotEndTheMission() {
        ScriptedChatModel model = new ScriptedChatModel().then(AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "Read", "{}")))
                .build());
        TodoStore todos = new TodoStore(16_384);
        ToolRegistry registry = TestPermissionConfig.registry(List.of(), events, new FileStateGuard(), todos,
                TestPermissionConfig.permissive(), TestPermissionConfig.allowOnce());
        Agent scout = scout(model, new AgentProperty(1, ".", true), registry, todos);

        assertThat(scout.run("найди ключи")).contains("предел");
        assertThat(events.events()).noneMatch(AgentEvent.TurnLimitReached.class::isInstance);
    }

    @Test
    void subagentGetsNoReminders() {
        ScriptedChatModel model = ScriptedChatModel.replyingWith("отчёт");

        subagent(model).run("найди ключи");

        assertThat(userTexts(model.lastPrompt().getInstructions())).containsExactly("найди ключи");
    }

    @Test
    void subagentSpeaksWithScoutPrompt() {
        ScriptedChatModel model = ScriptedChatModel.replyingWith("отчёт");

        subagent(model).run("найди ключи");

        assertThat(model.lastPrompt().getInstructions().getFirst().getText()).isEqualTo(SubAgentFactory.SUBAGENT_PROMPT);
    }

    @Test
    void mainAgentHearsAboutAgentTypesOnce() {
        ScriptedChatModel model = ScriptedChatModel.replyingWith("первый", "второй");
        Agent main = agent(model, events, new TaskStub());

        main.run("первый вопрос");
        main.run("второй вопрос");

        assertThat(userTexts(model.lastPrompt().getInstructions()))
                .filteredOn(text -> text.contains(SubAgentTool.LISTING_REMINDER))
                .hasSize(1);
    }

    @Test
    void mainAgentWithoutTaskHearsNothingAboutAgents() {
        ScriptedChatModel model = ScriptedChatModel.replyingWith("ответ");

        agent(model, events).run("вопрос");

        assertThat(userTexts(model.lastPrompt().getInstructions()))
                .noneMatch(text -> text.contains(SubAgentTool.LISTING_REMINDER));
    }

    @Test
    void taskReturnsReportAndAsksNotToRepeatTheWork() {
        SubAgentTool task = new SubAgentTool(factory(ScriptedChatModel.replyingWith("ключи: phone, tel")), events);

        ToolResult result = task.call(new SubAgentTool.Input("ключи west", "выпиши ключи"), TestPermissionConfig.context(new FileStateGuard()));

        assertThat(result.content()).isEqualTo("ключи: phone, tel\n\n" + SubAgentTool.AFTER_REPORT);
        List<AgentEvent> scouting = events.events().stream()
                .filter(event -> event instanceof AgentEvent.SubagentStarted || event instanceof AgentEvent.SubagentFinished)
                .toList();
        assertThat(scouting.getFirst()).isEqualTo(new AgentEvent.SubagentStarted("ключи west"));
        assertThat(scouting.getLast())
                .isInstanceOfSatisfying(AgentEvent.SubagentFinished.class,
                        finished -> assertThat(finished.reportChars()).isEqualTo("ключи: phone, tel".length()));
    }
}
