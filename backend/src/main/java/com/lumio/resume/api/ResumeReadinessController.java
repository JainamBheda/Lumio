package com.lumio.resume.api;
import org.springframework.security.core.annotation.AuthenticationPrincipal; import org.springframework.security.core.userdetails.UserDetails; import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/resume/me/readiness")
public final class ResumeReadinessController {
	private final ResumeReadinessService service; public ResumeReadinessController(ResumeReadinessService s){service=s;}
	@GetMapping public ResumeReadinessService.ReadinessResponse get(@AuthenticationPrincipal UserDetails u){return service.get(u==null?null:u.getUsername());}
}
