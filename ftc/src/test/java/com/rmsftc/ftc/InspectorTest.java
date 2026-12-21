package com.rmsftc.ftc;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.bttree.BehaviorNode;
import com.rmsftc.bttree.NodeStatus;
import com.rmsftc.bttree.nodes.ActionNode;
import com.rmsftc.bttree.nodes.SequenceNode;
import com.rmsftc.cmd1.cmd.CommandBase;
import com.rmsftc.cmd1.cmd.Commands;
import com.rmsftc.cmd1.scheduler.SchedulerImpl;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import com.rmsftc.dataflow.DataflowRuntimeImpl;
import com.rmsftc.dataflow.Nodes;
import com.rmsftc.fsm.Case;
import com.rmsftc.fsm.State;
import com.rmsftc.fsm.StateMachine;
import com.rmsftc.ftc.inspect.Inspector;
import com.rmsftc.ftc.inspect.InspectorHtml;
import com.rmsftc.ftc.inspect.InspectorJson;
import com.rmsftc.ftc.inspect.InspectorPage;
import com.rmsftc.ftc.inspect.InspectorSnapshot;
import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.utils.blackboard.Blackboard;
import com.rmsftc.utils.ftc.dashboard.Request;
import com.rmsftc.utils.ftc.dashboard.Response;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The live inspector end to end, without sockets: register every
 * architecture, snapshot, render JSON, and serve the page API by hand.
 * Also the Java example from the Inspector docs, compile-checked.
 */
class InspectorTest {

    enum BoardKey {
        HAS_POLLEN
    }

    private Inspector fullInspector() {
        SchedulerImpl cmd1 = new SchedulerImpl();
        cmd1.schedule(Commands.run(() -> {
        }, "drive"));
        StreamScheduler cmd2 = new StreamScheduler();
        cmd2.schedule(Streams.source(() -> 42).withName("armAngle")
                .requiring(Token.of("arm")));

        Blackboard board = new Blackboard();
        board.set("pose", "x=1,y=2");
        board.set(BoardKey.HAS_POLLEN, true);

        StateMachine machine = new StateMachine(
                new Case(State.of("idle")) {
                    @Override
                    public void onExecute() {
                    }
                },
                new Case(State.of("work")) {
                    @Override
                    public void onExecute() {
                    }
                });
        machine.start();

        BehaviorNode tree = new SequenceNode("root", board, Arrays.asList(
                new ActionNode("spin", board, null, () -> NodeStatus.RUNNING, null)));
        tree.tick();

        Fact<Boolean> has = Fact.flag("hasPollen");
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty(),
                WorldState.empty().with(has, true),
                Collections.singletonList(GoapAction.named("collect")
                        .effect(has, true).build()));
        agent.tick();

        ActorSystemImpl actors = new ActorSystemImpl();
        actors.spawn(new Actor<String>("intake") {
            @Override
            protected void receive(String message) {
            }
        });

        DataflowRuntimeImpl dataflow = new DataflowRuntimeImpl();
        Nodes.doubleSource(dataflow, () -> 3.5).named("shooterSpeed");

        return Inspector.create()
                .cmd1Scheduler(cmd1)
                .cmd2Scheduler(cmd2)
                .watchBlackboard("shared", board, "pose", "missingKey")
                .watchBlackboardKey("shared", board, BoardKey.HAS_POLLEN)
                .stateMachine("intake", machine)
                .tree("auto", tree)
                .agent("planner", agent)
                .actorSystem(actors)
                .dataflowRuntime(dataflow)
                .watchValue("battery", () -> 12.4);
    }

    @Test
    void snapshotCoversEveryArchitecture() {
        InspectorSnapshot snap = fullInspector().snapshot();
        assertTrue(snap.getErrors().isEmpty(), "errors: " + snap.getErrors());
        assertEquals(1, snap.getCmd1().getRunning().size());
        assertEquals(1, snap.getCmd2().getRunning().size());
        assertEquals("42", snap.getCmd2().getRunning().get(0).getValue());
        assertEquals(1, snap.getBlackboards().size());
        assertEquals(3, snap.getBlackboards().get(0).getEntries().size());
        assertEquals("pose", snap.getBlackboards().get(0).getEntries().get(0).getKey());
        assertTrue(snap.getBlackboards().get(0).getEntries().get(0).isPresent());
        assertEquals("x=1,y=2", snap.getBlackboards().get(0).getEntries().get(0).getValue());
        assertFalse(snap.getBlackboards().get(0).getEntries().get(1).isPresent());
        assertNull(snap.getBlackboards().get(0).getEntries().get(1).getValue());
        assertTrue(snap.getBlackboards().get(0).getEntries().get(2).isPresent());
        assertEquals("idle", snap.getMachines().get(0).getSnapshot().getCurrentState());
        assertEquals("root", snap.getTrees().get(0).getSnapshot().getName());
        assertEquals(NodeStatus.RUNNING, snap.getTrees().get(0).getSnapshot().getStatus());
        assertEquals("collect",
                snap.getAgents().get(0).getSnapshot().getPlan().get(0).getName());
        assertEquals(1, snap.getActors().getActors().size());
        assertEquals("intake", snap.getActors().getActors().get(0).getName());
        assertEquals("3.5", snap.getDataflow().getValues().get(0).getValue());
        assertEquals("battery", snap.getValues().get(0).getName());
        assertEquals("12.4", snap.getValues().get(0).getValue());
    }

    @Test
    void jsonHasEverySectionAndEscapesText() {
        String json = InspectorJson.toJson(fullInspector().snapshot());
        for (String key : Arrays.asList("\"timestampMs\"", "\"cmd1\"", "\"cmd2\"",
                "\"blackboards\"", "\"machines\"", "\"trees\"", "\"agents\"",
                "\"actors\"", "\"dataflow\"", "\"values\"", "\"errors\"",
                "\"conflicts\"", "\"armAngle\"", "\"shooterSpeed\"")) {
            assertTrue(json.contains(key), "missing " + key + " in " + json);
        }
        // Unregistered sections are null/empty, never missing keys.
        String empty = InspectorJson.toJson(Inspector.create().snapshot());
        assertTrue(empty.contains("\"cmd1\":null"), empty);
        assertTrue(empty.contains("\"machines\":[]"), empty);

        Blackboard board = new Blackboard();
        board.set("evil", "<script>alert(\"x\")</script>");
        String escaped = InspectorJson.toJson(Inspector.create()
                .watchBlackboard("b", board, "evil").snapshot());
        assertFalse(escaped.contains("<script>alert(\"x\")"), escaped);
        assertTrue(escaped.contains("\\\"x\\\""), escaped);
    }

    @Test
    void pageServesDataReadOnly() {
        InspectorPage page = new InspectorPage(fullInspector());
        assertEquals("inspector", page.id());
        assertEquals("Behavior Inspector", page.title());

        Response data = page.onApi(new Request("GET", "/data",
                "/api/page/inspector/data", "/data", null, null, ""));
        assertEquals(200, data.status);
        assertTrue(data.body().contains("\"cmd1\""), data.body());

        Response bare = page.onApi(new Request("GET", "/",
                "/api/page/inspector", "/", null, null, ""));
        assertEquals(200, bare.status);

        // Read-only: writes are refused, unknown routes 404.
        Response post = page.onApi(new Request("POST", "/data",
                "/api/page/inspector/data", "/data", null, null, "{}"));
        assertEquals(405, post.status);
        Response unknown = page.onApi(new Request("GET", "/cancel",
                "/api/page/inspector/cancel", "/cancel", null, null, ""));
        assertEquals(404, unknown.status);
    }

    @Test
    void htmlPollsDataAndRendersEverySection() {
        String html = InspectorHtml.pageHtml();
        assertTrue(html.contains("/api/page/inspector/data"), html);
        assertTrue(html.contains("setTimeout(poll,250)"), html);
        for (String section : Arrays.asList("cmd1 commands", "cmd2 commands",
                "Blackboards", "State machines", "Behavior trees", "GOAP agents",
                "Actors", "Dataflow", "Requirement conflicts", "Dead letters")) {
            assertTrue(html.contains(section), "missing section " + section);
        }
        // Robot text is escaped before it reaches the DOM.
        assertTrue(html.contains("function esc("), html);
        assertEquals(html, new InspectorPage(Inspector.create()).html());
    }

    @Test
    void oneBrokenSectionDoesNotHideTheRest() {
        Inspector inspector = Inspector.create()
                .cmd2Scheduler(new StreamScheduler())
                .watchValue("boom", () -> {
                    throw new IllegalStateException("unplugged");
                })
                .watchValue("fine", () -> 1);
        InspectorSnapshot snap = inspector.snapshot();
        assertNotNull(snap.getCmd2());
        assertEquals("<error: IllegalStateException>", snap.getValues().get(0).getValue());
        assertEquals("1", snap.getValues().get(1).getValue());
    }

    @Test
    void defaultsWireTheSharedInstances() {
        InspectorSnapshot snap = Inspector.defaults().snapshot();
        assertNotNull(snap.getCmd1());
        assertNotNull(snap.getCmd2());
        assertNotNull(snap.getActors());
        assertNotNull(snap.getDataflow());
        assertEquals(1, snap.getBlackboards().size());
        assertEquals("shared", snap.getBlackboards().get(0).getName());
    }

    @Test
    void javaExampleFromTheDocsCompilesAndRuns() {
        // The smallest example in Inspector's docs, with a local scheduler
        // standing in for the shared one so the test stays isolated.
        SchedulerImpl scheduler = new SchedulerImpl();
        Blackboard blackboard = scheduler.blackboard();
        blackboard.set("hasPollen", true);
        Inspector inspector = Inspector.create()
                .cmd1Scheduler(scheduler)
                .watchBlackboard("shared", blackboard, "pose", "hasPollen");
        InspectorPage page = new InspectorPage(inspector);
        assertEquals("inspector", page.id());
        assertTrue(inspector.snapshot().getBlackboards().get(0)
                .getEntries().get(1).isPresent());
        assertEquals(new HashMap<>(), inspector.snapshot().getErrors());
    }

    @Test
    void commandBaseSnapshotExample() {
        // A named cmd1 command shows its name, type, and requirements.
        SchedulerImpl scheduler = new SchedulerImpl();
        CommandBase command = Commands.run(() -> {
        }, "intake");
        scheduler.schedule(command);
        InspectorSnapshot snap = Inspector.create().cmd1Scheduler(scheduler).snapshot();
        assertEquals(1, snap.getCmd1().getRunning().size());
        assertEquals(Arrays.asList("intake"),
                snap.getCmd1().getRunning().get(0).getRequirements());
    }
}
