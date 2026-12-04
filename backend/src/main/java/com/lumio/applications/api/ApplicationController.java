package com.lumio.applications.api;
import java.util.List; import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal; import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*; import jakarta.validation.Valid;
@RestController @RequestMapping("/api/v1/applications")
public final class ApplicationController {
	private final ApplicationService service; public ApplicationController(ApplicationService s){service=s;}
	@GetMapping public List<ApplicationResponses.Application> list(@AuthenticationPrincipal UserDetails u){return service.list(email(u));}
	@PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) public ApplicationResponses.Application create(@AuthenticationPrincipal UserDetails u,@Valid @RequestBody ApplicationRequests.CreateRequest r){return service.create(email(u),r);}
	@PutMapping("/{id}") public ApplicationResponses.Application update(@AuthenticationPrincipal UserDetails u,@PathVariable UUID id,@Valid @RequestBody ApplicationRequests.UpdateRequest r){return service.update(email(u),id,r);}
	@PostMapping("/{id}/undo") public ApplicationResponses.Application undo(@AuthenticationPrincipal UserDetails u,@PathVariable UUID id){return service.undo(email(u),id);}
	@DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void delete(@AuthenticationPrincipal UserDetails u,@PathVariable UUID id){service.delete(email(u),id);}
	private static String email(UserDetails u){return u==null?null:u.getUsername();}
}
