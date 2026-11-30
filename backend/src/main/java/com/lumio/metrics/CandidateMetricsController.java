package com.lumio.metrics;
import java.util.Map;import org.springframework.security.core.annotation.AuthenticationPrincipal;import org.springframework.security.core.userdetails.UserDetails;import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/metrics")public class CandidateMetricsController{
	private final CandidateMetricsService service;public CandidateMetricsController(CandidateMetricsService s){service=s;}
	@GetMapping("/me")public CandidateMetricsService.Metrics me(@AuthenticationPrincipal UserDetails user){return service.forUser(user==null?null:user.getUsername());}
}
