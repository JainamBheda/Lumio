package com.lumio;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
public class LumioBackendApplication {

	public static void main(String[] args) {
		// Keep JDBC startup parameters portable across hosts with legacy timezone IDs.
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(LumioBackendApplication.class, args);
	}

}
