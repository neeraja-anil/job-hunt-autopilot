package com.jobhunt.platform.status;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/platform")
class StatusController {

	private static final Logger log = LoggerFactory.getLogger(StatusController.class);

	private static final int VALIDATION_TIMEOUT_SECONDS = 2;

	private final DataSource dataSource;

	private final Environment environment;

	StatusController(DataSource dataSource, Environment environment) {
		this.dataSource = dataSource;
		this.environment = environment;
	}

	@GetMapping("/status")
	PlatformStatus status() {
		return new PlatformStatus(activeProfile(), databaseStatus());
	}

	private String activeProfile() {
		String[] active = environment.getActiveProfiles();
		return active.length == 0 ? "default" : String.join(",", active);
	}

	private ComponentStatus databaseStatus() {
		try (Connection connection = dataSource.getConnection()) {
			return connection.isValid(VALIDATION_TIMEOUT_SECONDS) ? ComponentStatus.UP : ComponentStatus.DOWN;
		}
		catch (SQLException | RuntimeException ex) {
			log.warn("Database status check failed: {}", ex.getMessage());
			return ComponentStatus.DOWN;
		}
	}

}
