package com.lumio.company.api;

import java.time.Duration;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves an employer's cached logo to signed-in candidates. The bytes were checked to be a raster image when stored;
 * they are served with their checked type, no sniffing and a policy that runs nothing, so a hostile file can't act
 * as a page.
 */
@RestController
@RequestMapping("/api/v1/companies")
public class CompanyLogoController {

	private final CompanyInfoService info;

	public CompanyLogoController(CompanyInfoService info) {
		this.info = info;
	}

	@GetMapping("/{companyId}/logo")
	public ResponseEntity<byte[]> logo(@PathVariable UUID companyId,
			@RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
		return info.logo(companyId).map(logo -> {
			String tag = "\"" + logo.sha256() + "\"";
			var response = (tag.equals(ifNoneMatch) ? ResponseEntity.status(HttpStatus.NOT_MODIFIED) : ResponseEntity.ok())
					.eTag(tag)
					.cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
					.header("X-Content-Type-Options", "nosniff")
					.header("Content-Security-Policy", "default-src 'none'; sandbox")
					.header("Content-Disposition", "inline; filename=\"logo\"");
			return tag.equals(ifNoneMatch) ? response.<byte[]>build()
					: response.contentType(MediaType.parseMediaType(logo.contentType())).body(logo.bytes());
		}).orElseGet(() -> ResponseEntity.notFound().build());
	}
}
