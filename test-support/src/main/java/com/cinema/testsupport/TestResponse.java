package com.cinema.testsupport;

import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

public record TestResponse(int status, JsonNode body, HttpHeaders headers) {

    public String code() {
        return body.path("code").asString();
    }

    public String text(String field) {
        return body.path(field).asString();
    }
}
