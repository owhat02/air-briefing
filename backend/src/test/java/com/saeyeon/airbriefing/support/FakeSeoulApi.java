package com.saeyeon.airbriefing.support;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;

/** 서울시 OpenAPI 대신 미리 넣어 둔 응답을 순서대로 돌려주는 로컬 서버. */
public class FakeSeoulApi implements AutoCloseable {
    private record Reply(int status, String body) {}

    private final HttpServer server;
    private final Deque<Reply> replies = new ArrayDeque<>();
    private final AtomicInteger hits = new AtomicInteger();
    private volatile String lastPath;

    public FakeSeoulApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            lastPath = exchange.getRequestURI().getPath();
            Reply reply;
            synchronized (replies) {
                reply = replies.isEmpty() ? new Reply(500, "{}") : replies.poll();
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public FakeSeoulApi reply(int status, String body) {
        synchronized (replies) {
            replies.add(new Reply(status, body));
        }
        return this;
    }

    public void reset() {
        synchronized (replies) {
            replies.clear();
        }
        hits.set(0);
        lastPath = null;
    }

    public int hits() {
        return hits.get();
    }

    public String lastPath() {
        return lastPath;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
