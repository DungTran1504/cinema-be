package com.cinema.realtime;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

final class Messages {

    static final JsonMapper JSON = JsonMapper.builder().build();

    private Messages() {
    }

    static String typed(String type, String json) {
        ObjectNode node = (ObjectNode) JSON.readTree(json);
        node.put("type", type);
        return JSON.writeValueAsString(node);
    }

    static String simple(String type) {
        return "{\"type\":\"" + type + "\"}";
    }

    static String error(String code) {
        return "{\"type\":\"error\",\"code\":\"" + code + "\"}";
    }
}
