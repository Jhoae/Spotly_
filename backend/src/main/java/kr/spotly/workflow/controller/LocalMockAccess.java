package kr.spotly.workflow.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class LocalMockAccess {
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    private LocalMockAccess() {}

    static void requireLoopback(HttpServletRequest connection) {
        if (!LOOPBACK.contains(connection.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
