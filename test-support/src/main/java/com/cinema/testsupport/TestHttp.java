package com.cinema.testsupport;

import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

/** HTTP client cho test: không ném lỗi theo mã trạng thái, trả JSON đã parse. */
public class TestHttp {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient client;

    public TestHttp(int port) {
        this.client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(s -> true, (req, res) -> { })
                .build();
    }

    public TestResponse get(String path, Map<String, String> headers) {
        return exchange(HttpMethod.GET, path, null, headers);
    }

    public TestResponse post(String path, Object body, Map<String, String> headers) {
        return exchange(HttpMethod.POST, path, body, headers);
    }

    public TestResponse put(String path, Object body, Map<String, String> headers) {
        return exchange(HttpMethod.PUT, path, body, headers);
    }

    public TestResponse patch(String path, Object body, Map<String, String> headers) {
        return exchange(HttpMethod.PATCH, path, body, headers);
    }

    public TestResponse delete(String path, Map<String, String> headers) {
        return exchange(HttpMethod.DELETE, path, null, headers);
    }

    public TestResponse exchange(HttpMethod method, String path, Object body, Map<String, String> headers) {
        var spec = client.method(method).uri(path).headers(h -> headers.forEach(h::set));
        if (body != null) {
            spec = spec.contentType(MediaType.APPLICATION_JSON).body(body instanceof String s ? s : JSON.writeValueAsString(body));
        }
        return spec.exchange((req, res) -> {
            byte[] bytes = res.getBody().readAllBytes();
            JsonNode node = bytes.length == 0 ? MissingNode.getInstance() : parse(bytes);
            return new TestResponse(res.getStatusCode().value(), node, res.getHeaders());
        });
    }

    public TestResponse postMultipart(String path, String filename, String contentType, byte[] bytes, Map<String, String> headers) {
        var parts = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        var fileHeaders = new org.springframework.http.HttpHeaders();
        fileHeaders.setContentType(MediaType.parseMediaType(contentType));
        fileHeaders.setContentDispositionFormData("file", filename);
        parts.add("file", new org.springframework.http.HttpEntity<>(bytes, fileHeaders));
        return client.post().uri(path).headers(h -> headers.forEach(h::set)).contentType(MediaType.MULTIPART_FORM_DATA).body(parts)
                .exchange((req, res) -> {
                    byte[] b = res.getBody().readAllBytes();
                    return new TestResponse(res.getStatusCode().value(), b.length == 0 ? MissingNode.getInstance() : parse(b), res.getHeaders());
                });
    }

    public byte[] getBytes(String path) {
        return client.get().uri(path).retrieve().body(byte[].class);
    }

    public static Map<String, String> bearer(String token) {
        return Map.of("Authorization", "Bearer " + token);
    }

    private static JsonNode parse(byte[] bytes) {
        try {
            return JSON.readTree(bytes);
        } catch (RuntimeException e) {
            return JSON.getNodeFactory().stringNode(new String(bytes));
        }
    }
}
