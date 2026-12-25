package com.krikbuzz.controller;

import com.krikbuzz.ws.WebSocketHub;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {
    private final WebSocketHub webSocketHub;

    @Value("${krikbuzz.instance-id:node-1}")
    private String instanceId;

    @Value("${krikbuzz.redis.enabled:false}")
    private boolean redisEnabled;

    public HealthController(WebSocketHub webSocketHub) {
        this.webSocketHub = webSocketHub;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", "ok");
        res.put("instance", instanceId);
        res.put("redisPubSub", redisEnabled);
        res.put("wsConnections", webSocketHub.getTotalConnections());
        return res;
    }
}
