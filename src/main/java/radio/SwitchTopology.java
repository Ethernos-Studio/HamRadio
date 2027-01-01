package radio;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Pure RF coax switch topology helpers (no Minecraft classes, safe for offline unit tests). */
public final class SwitchTopology {
    public record PortLink(String peerSerial, int port) {}

    /** Local link view on a device: peerSerial is the remote device, port is local port on the owner, metres is cable length. */
    public record Link(String peerSerial, int port, long metres) {}
    public record Node(String serial, boolean switchNode, boolean on, int switchCh, List<Link> links) {}
    /** A reachable endpoint with summed physical cable metres, traversed switch count and first cable's remote serial. */
    public record Reach(String serial, long metres, int switches, String firstPeer) {}

    private record Edge(String to, long metres, int switches) {}
    private record State(String vertex, long metres, int switches, String firstPeer) {}

    /** Switch-side links on the selected output channel (0..3); the IN cable uses port -1. */
    public static List<PortLink> selectedOutLinks(List<PortLink> links, int switchCh) {
        var out = new ArrayList<PortLink>();
        int ch = Math.clamp(switchCh, 0, 3);
        for (PortLink l : links) if (l.port() == ch) out.add(l);
        return out;
    }

    public static PortLink inputLink(List<PortLink> links) {
        for (PortLink l : links) if (l.port() < 0) return l;
        return null;
    }

    /**
     * Single-switch helper retained for callers/tests: from a radio on IN to the antenna on the selected OUT channel;
     * from an antenna to the radio on IN only when this antenna's channel is currently selected on the switch.
     */
    public static List<String> throughSwitch(boolean ownIsRadio, String mySerial, List<PortLink> switchLinks, boolean switchOn, int switchCh) {
        if (!switchOn) return List.of();
        if (ownIsRadio) {
            var out = selectedOutLinks(switchLinks, switchCh);
            return out.isEmpty() ? List.of() : List.of(out.get(0).peerSerial());
        }
        int myCh = -1;
        for (PortLink sl : switchLinks) if (sl.peerSerial().equals(mySerial)) { myCh = sl.port(); break; }
        if (myCh < 0 || myCh != Math.clamp(switchCh, 0, 3)) return List.of();
        PortLink in = inputLink(switchLinks);
        return in == null ? List.of() : List.of(in.peerSerial());
    }

    private static String inV(String serial) { return serial + "#in"; }
    private static String outV(String serial) { return serial + "#out"; }

    private static String portVertex(Node sw, int localPort) {
        if (localPort < 0) return inV(sw.serial());
        return localPort == Math.clamp(sw.switchCh(), 0, 3) ? outV(sw.serial()) : null;
    }

    private static Link peerLink(Node peer, String mySerial) {
        if (peer == null) return null;
        for (Link l : peer.links()) if (l.peerSerial().equals(mySerial)) return l;
        return null;
    }

    private static void addDirectedEdge(Map<String, List<Edge>> adj, String from, String to, long metres, int switches) {
        if (from == null || to == null || from.equals(to)) return;
        adj.computeIfAbsent(from, k -> new ArrayList<>()).add(new Edge(to, Math.max(0, metres), switches));
    }

    private static void addEdge(Map<String, List<Edge>> adj, String a, String b, long metres, int switches) {
        if (a == null || b == null || a.equals(b)) return;
        addDirectedEdge(adj, a, b, metres, switches);
        addDirectedEdge(adj, b, a, metres, switches);
    }

    /**
     * Builds the conducted RF graph: switch nodes are split into an IN vertex and the currently selected OUT vertex,
     * bridged by a 0 m internal arc counting 1 switch hop. Unselected OUT ports and off/burnt switches conduct nothing.
     * Cable metres are counted once per physical cable on the path; traversal is cycle-safe.
     */
    private static Map<String, List<Edge>> conductedGraph(Map<String, Node> nodes) {
        Map<String, List<Edge>> adj = new HashMap<>();
        for (Node n : nodes.values()) {
            if (n.switchNode() && n.on()) addEdge(adj, inV(n.serial()), outV(n.serial()), 0, 1);
        }
        // 1) Direct non-switch <-> non-switch coax cables: each side adds its own directed half using its local length.
        for (Node n : nodes.values()) {
            if (n.switchNode()) continue;
            for (Link l : n.links()) {
                Node p = nodes.get(l.peerSerial());
                if (p != null && !p.switchNode()) addDirectedEdge(adj, n.serial(), p.serial(), l.metres(), 0);
            }
        }
        // 2) Switch port attachments: each switch's own link record carries the authoritative local port on that switch.
        //    Non-switch peers attach once from the switch side; switch-to-switch cascade cables are added once by serial order.
        for (Node sw : nodes.values()) {
            if (!sw.switchNode()) continue;
            for (Link l : sw.links()) {
                String portNode = portVertex(sw, l.port());
                if (portNode == null) continue; // unselected OUT port conducts nothing
                Node peer = nodes.get(l.peerSerial());
                if (peer == null) continue;
                if (!peer.switchNode()) {
                    addEdge(adj, portNode, peer.serial(), l.metres(), 0);
                } else if (sw.serial().compareTo(peer.serial()) < 0) {
                    Link pl = peerLink(peer, sw.serial());
                    String peerPortNode = pl != null ? portVertex(peer, pl.port()) : null;
                    addEdge(adj, portNode, peerPortNode, l.metres(), 0);
                }
            }
        }
        return adj;
    }

    /**
     * All non-switch endpoints reachable from startSerial through direct coax and conducted switch paths.
     * Prefers fewer switch hops (lower insertion loss), then fewer cable metres. Never returns startSerial itself.
     */
    private static String ownerSerial(String vertex) {
        int hash = vertex.indexOf('#');
        return hash < 0 ? vertex : vertex.substring(0, hash);
    }

    public static Map<String, Reach> reachable(Map<String, Node> nodes, String startSerial) {
        if (nodes == null || startSerial == null || !nodes.containsKey(startSerial)) return Map.of();
        Map<String, List<Edge>> adj = conductedGraph(nodes);
        Map<String, Reach> best = new HashMap<>();
        PriorityQueue<State> queue = new PriorityQueue<>(Comparator.comparingInt((State s) -> s.switches()).thenComparingLong(State::metres));
        queue.add(new State(startSerial, 0, 0, startSerial));
        best.put(startSerial, new Reach(startSerial, 0, 0, startSerial));
        while (!queue.isEmpty()) {
            State cur = queue.poll();
            Reach known = best.get(cur.vertex());
            if (known != null && (known.switches() != cur.switches() || known.metres() != cur.metres())) continue;
            for (Edge e : adj.getOrDefault(cur.vertex(), List.of())) {
                long nm = cur.metres() + e.metres();
                int ns = cur.switches() + e.switches();
                String fp = cur.vertex().equals(startSerial) ? ownerSerial(e.to()) : cur.firstPeer();
                Reach prev = best.get(e.to());
                if (prev != null && (prev.switches() < ns || prev.switches() == ns && prev.metres() <= nm)) continue;
                best.put(e.to(), new Reach(e.to(), nm, ns, fp));
                queue.add(new State(e.to(), nm, ns, fp));
            }
        }
        Map<String, Reach> out = new LinkedHashMap<>();
        for (var entry : best.entrySet()) {
            String serial = entry.getKey();
            if (serial.equals(startSerial) || serial.contains("#")) continue;
            Node node = nodes.get(serial);
            if (node == null || node.switchNode()) continue;
            out.put(serial, entry.getValue());
        }
        return out;
    }

    /**
     * Control-plane discovery: all devices physically reachable over coax wiring ignoring switch channel selection,
     * so rotators on every output channel of a switch remain controllable while RF follows the selected channel.
     */
    public static List<String> controlReachable(Map<String, Node> nodes, String startSerial, int maxDevices) {
        if (nodes == null || startSerial == null || !nodes.containsKey(startSerial)) return List.of();
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        seen.add(startSerial);
        queue.add(startSerial);
        while (!queue.isEmpty() && out.size() < maxDevices) {
            String cur = queue.poll();
            Node n = nodes.get(cur);
            if (n == null) continue;
            for (Link l : n.links()) {
                String p = l.peerSerial();
                if (!nodes.containsKey(p) || !seen.add(p)) continue;
                out.add(p);
                queue.add(p);
                if (out.size() >= maxDevices) break;
            }
        }
        return out;
    }

    private SwitchTopology() {}
}
