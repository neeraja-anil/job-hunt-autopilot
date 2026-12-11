package com.jobhunt;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

@SpringBootApplication
@Modulithic(sharedModules = "platform")
public class JobHuntApplication {

	public static void main(String[] args) {
		SpringApplication.run(JobHuntApplication.class, args);
	}

}
