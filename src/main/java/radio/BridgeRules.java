package radio;

/** Pure WebBridge endpoint rules with no HttpClient/executor side effects (offline-testable). */
final class BridgeRules {
    private BridgeRules() {}

    static boolean isLoopbackEndpoint(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            if (host == null) return false;
            if (host.equalsIgnoreCase("localhost") || host.equals("::1") || host.equals("[::1]")) return true;
            return host.matches("127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
        } catch (Exception e) {
            return false;
        }
    }
}
