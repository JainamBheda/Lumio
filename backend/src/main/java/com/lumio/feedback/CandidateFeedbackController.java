package com.lumio.feedback;
import java.util.UUID;import org.springframework.http.HttpStatus;import org.springframework.security.core.annotation.AuthenticationPrincipal;import org.springframework.security.core.userdetails.UserDetails;import org.springframework.web.bind.annotation.*;import jakarta.validation.Valid;import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/v1/feedback") public class CandidateFeedbackController{
	private final CandidateFeedbackService service;public CandidateFeedbackController(CandidateFeedbackService s){service=s;}
	@PostMapping @ResponseStatus(HttpStatus.NO_CONTENT)public void submit(@AuthenticationPrincipal UserDetails user,@Valid @RequestBody Request request){service.submit(user==null?null:user.getUsername(),request);}
	public record Request(@NotBlank @Pattern(regexp="MATCH_QUALITY|JOB_FRESHNESS|GENERAL")String category,@Min(1)@Max(5)int rating,@Size(max=1000)String comment,UUID jobId){}
}
