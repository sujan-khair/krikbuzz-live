package com.krikbuzz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.ws.WebSocketHub;
import com.krikbuzz.ws.WebSocketHub.ReplayItem;
import com.krikbuzz.ws.WebSocketHub.SessionState;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

class WebSocketHubTest {

    private WebSocketSession fakeSession(String id, List<String> sent) {
        return (WebSocketSession) Proxy.newProxyInstance(
                WebSocketSession.class.getClassLoader(),
                new Class<?>[]{WebSocketSession.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "isOpen" -> true;
                    case "sendMessage" -> {
                        if (args[0] instanceof TextMessage msg) {
                            sent.add(msg.getPayload());
                        }
                        yield null;
                    }
                    case "close" -> null;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakeWebSocketSession(" + id + ")";
                    default -> null;
                }
        );
    }

    @Test
    void replaysMissedBallsInOrderAndDeduplicatesBufferedLiveEvents() {
        Executor direct = Runnable::run;
        WebSocketHub hub = new WebSocketHub(new ObjectMapper(), direct);

        List<String> sent = new ArrayList<>();
        WebSocketSession session = fakeSession("s-1", sent);
        SessionState state = hub.register("demo", session);

        hub.broadcast("demo", "{\"type\":\"ball\",\"seq\":4}", 4);
        hub.broadcast("demo", "{\"type\":\"ball\",\"seq\":5}", 5);

        assertTrue(sent.isEmpty());

        List<ReplayItem> replay = List.of(
                new ReplayItem(3, "{\"type\":\"ball\",\"seq\":3}"),
                new ReplayItem(4, "{\"type\":\"ball\",\"seq\":4}")
        );
        hub.replayItemsAndActivate(state, replay, 2);

        assertEquals(3, sent.size());
        assertTrue(sent.get(0).contains("\"seq\":3"));
        assertTrue(sent.get(1).contains("\"seq\":4"));
        assertTrue(sent.get(2).contains("\"seq\":5"));
        assertTrue(state.live);

        hub.broadcast("demo", "{\"type\":\"ball\",\"seq\":5}", 5);
        assertEquals(3, sent.size());

        hub.broadcast("demo", "{\"type\":\"ball\",\"seq\":6}", 6);
        assertEquals(4, sent.size());
        assertTrue(sent.get(3).contains("\"seq\":6"));
    }
}
