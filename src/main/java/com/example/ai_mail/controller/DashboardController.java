package com.example.ai_mail.controller;

import com.example.ai_mail.service.DashboardService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Controller
public class DashboardController {
    private final DashboardService dashboard;
    DashboardController(DashboardService dashboard) { this.dashboard = dashboard; }

    @GetMapping("/dashboard")
    public String page() { return "dashboard"; }

    @ResponseBody @GetMapping("/api/graph/overview")
    public Map<String,List<Map<String,Object>>> graph() { return dashboard.overview(); }

    @ResponseBody @GetMapping("/api/analytics/summary")
    public Map<String,Map<String,Long>> summary() { return dashboard.summary(); }
}
