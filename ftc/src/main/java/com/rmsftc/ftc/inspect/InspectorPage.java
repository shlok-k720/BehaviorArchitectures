package com.rmsftc.ftc.inspect;

import com.rmsftc.utils.ftc.dashboard.Page;
import com.rmsftc.utils.ftc.dashboard.Request;
import com.rmsftc.utils.ftc.dashboard.Response;

import java.util.Objects;

/**
 * Live inspector page for UtilDashboard: running commands (cmd1 and
 * cmd2), requirement conflicts, watched blackboard keys, stream and
 * dataflow values, GOAP plans, behavior-tree node states, FSM state, and
 * actor mailboxes/supervision — updating a few times a second.
 *
 * <pre>
 * UtilDashboard dashboard = UtilDashboard.getInstance();
 * dashboard.addPage(new InspectorPage(Inspector.defaults()));
 * dashboard.start(); // page at http://&lt;robot-ip&gt;:20373/inspector
 * </pre>
 *
 * <p>An {@code ArchitecturalOpMode} gets this for free:
 * {@code enableDashboard()} adds the page, wired to the OpMode's
 * schedulers, machines, trees, and agents. Register blackboard keys to
 * watch with {@code inspector().watchBlackboard(...)}.
 *
 * <p><b>Read-only, deliberately.</b> There is no cancel/restart button:
 * the dashboard has no password, and a stray tap (or anyone on the pit
 * network) must not be able to change what the robot is doing mid-match.
 * The API answers {@code GET /api/page/inspector/data} with the JSON
 * snapshot and rejects every other method with 405.
 *
 * <p>The page polls that endpoint every 250 ms from inline script (no
 * external assets, works offline in the pit) and re-renders in place.
 * Polling instead of server push keeps the page correct even when it is
 * opened after the dashboard started, and costs one small JSON snapshot
 * per poll. Pause with the button to read a frozen frame; the age line
 * always says how old the data on screen is.
 */
public final class InspectorPage extends Page {

    /** Page id; the page lives at {@code /inspector}. */
    public static final String ID = "inspector";

    private final Inspector inspector;

    public InspectorPage(Inspector inspector) {
        this.inspector = Objects.requireNonNull(inspector, "inspector");
    }

    /** The inspector this page renders. Register more sources on it any time. */
    public Inspector inspector() {
        return inspector;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "Behavior Inspector";
    }

    @Override
    public String description() {
        return "Live commands, conflicts, blackboard, trees, FSM, GOAP, actors, dataflow.";
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public String html() {
        return InspectorHtml.pageHtml();
    }

    /**
     * {@code GET /data} (or {@code /snapshot}, or the bare page API) —
     * the current snapshot as JSON. Everything else is refused: this page
     * never changes robot state.
     */
    @Override
    public Response onApi(Request request) {
        String route = request.subPath == null ? "/" : request.subPath;
        if (!request.isGet()) {
            return Response.error(405,
                    "inspector is read-only; GET /api/page/inspector/data");
        }
        if ("/".equals(route) || "/data".equals(route) || "/snapshot".equals(route)) {
            return Response.json(InspectorJson.toJson(inspector.snapshot()));
        }
        return Response.notFound("unknown inspector route: " + route);
    }
}
