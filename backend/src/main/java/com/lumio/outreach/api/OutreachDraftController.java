package com.lumio.outreach.api;
import java.util.List; import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal; import org.springframework.security.core.userdetails.UserDetails; import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
@RestController @RequestMapping("/api/v1/outreach/drafts")
public final class OutreachDraftController {
	private final OutreachDraftService service; public OutreachDraftController(OutreachDraftService s){service=s;}
	@GetMapping public List<OutreachResponses.Draft> list(@AuthenticationPrincipal UserDetails u){return service.list(email(u));}
	@PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) public OutreachResponses.Draft generate(@AuthenticationPrincipal UserDetails u,@Valid @RequestBody OutreachRequests.GenerateRequest r){return service.generate(email(u),r);}
	@PutMapping("/{id}") public OutreachResponses.Draft edit(@AuthenticationPrincipal UserDetails u,@PathVariable UUID id,@Valid @RequestBody OutreachRequests.EditRequest r){return service.edit(email(u),id,r);}
	@DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void delete(@AuthenticationPrincipal UserDetails u,@PathVariable UUID id){service.delete(email(u),id);}
	private static String email(UserDetails u){return u==null?null:u.getUsername();}
}
