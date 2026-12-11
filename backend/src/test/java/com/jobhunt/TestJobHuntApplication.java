package com.jobhunt;

import org.springframework.boot.SpringApplication;

/** Runs the app locally against a throwaway Testcontainers Postgres: {@code ./mvnw spring-boot:test-run}. */
public class TestJobHuntApplication {

	public static void main(String[] args) {
		SpringApplication.from(JobHuntApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
