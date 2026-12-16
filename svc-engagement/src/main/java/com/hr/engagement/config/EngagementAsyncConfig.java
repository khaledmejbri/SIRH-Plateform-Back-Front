package com.hr.engagement.config;

import com.hr.commun.planif.VerrouPlanificateur;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class EngagementAsyncConfig {

	@Bean(name = "engagementVirtualExecutor", destroyMethod = "close")
	public ExecutorService engagementVirtualExecutor() {
		return Executors.newVirtualThreadPerTaskExecutor();
	}

	@Bean
	public VerrouPlanificateur verrouPlanificateur(DataSource dataSource) {
		return new VerrouPlanificateur(dataSource);
	}
}
