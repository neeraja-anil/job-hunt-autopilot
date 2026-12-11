package com.jobhunt.platform.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StatusControllerTest {

	private final DataSource dataSource = mock(DataSource.class);

	private final MockEnvironment environment = new MockEnvironment();

	@Test
	void reportsTheActiveProfileAndAHealthyDatabase() throws SQLException {
		Connection connection = mock(Connection.class);
		given(connection.isValid(anyInt())).willReturn(true);
		given(dataSource.getConnection()).willReturn(connection);
		environment.setActiveProfiles("local");

		assertThat(controller().status()).isEqualTo(new PlatformStatus("local", ComponentStatus.UP));
	}

	@Test
	void reportsDownWhenTheConnectionIsNotValid() throws SQLException {
		Connection connection = mock(Connection.class);
		given(connection.isValid(anyInt())).willReturn(false);
		given(dataSource.getConnection()).willReturn(connection);

		assertThat(controller().status()).isEqualTo(new PlatformStatus("default", ComponentStatus.DOWN));
	}

	@Test
	void reportsDownWhenTheDatabaseIsUnreachable() throws SQLException {
		given(dataSource.getConnection()).willThrow(new SQLException("connection refused"));

		assertThat(controller().status()).isEqualTo(new PlatformStatus("default", ComponentStatus.DOWN));
	}

	private StatusController controller() {
		return new StatusController(dataSource, environment);
	}

}
