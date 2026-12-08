import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Kiểm tay kênh realtime: java scripts/WsCheck.java <showtimeId> [ws://localhost:18083/ws]
 * In ảnh chụp đầu tiên rồi chờ tối đa 30 giây để in các delta (hãy giữ/nhả ghế ở cửa sổ khác).
 */
public class WsCheck {

    public static void main(String[] args) throws Exception {
        String url = args.length > 1 ? args[1] : "ws://localhost:18083/ws";
        var messages = new LinkedBlockingQueue<String>();
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(url), new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                messages.add(data.toString());
                w.request(1);
                return null;
            }
        }).get(5, TimeUnit.SECONDS);
        ws.sendText("{\"type\":\"subscribe\",\"showtimeId\":\"" + args[0] + "\"}", true);
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end) {
            String m = messages.poll(1, TimeUnit.SECONDS);
            if (m != null) {
                System.out.println(m.length() > 300 ? m.substring(0, 300) + "…" : m);
                if (m.contains("\"delta\"")) {
                    break;
                }
            }
        }
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "xong").join();
    }
}
