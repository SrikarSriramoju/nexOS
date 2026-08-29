package com.nexos.system;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    @GetMapping("/info")
    public Map<String, Object> info() {
        return Map.of(
            "hostname", "nexos",
            "os", "Linux",
            "uptimeSeconds", 0
        );
    }
}
