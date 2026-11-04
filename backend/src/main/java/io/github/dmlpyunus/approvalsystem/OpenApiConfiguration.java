package io.github.dmlpyunus.approvalsystem;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** API description for Swagger UI, with an Authorize button for bearer tokens and for the keys of connected systems. */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

	@Bean
	OpenAPI openApi() {
		return new OpenAPI()
			.info(new Info()
				.title("Multi-Level Approval System")
				.description("A multi-party approval gate, shown on a stock trading demo. "
						+ "Log in with POST /api/auth/login (demo users: password 'demo'), "
						+ "then use Authorize with the returned access token. "
						+ "Connected systems call /api/requests with the key of their system (systemKey) instead.")
				.version("v1")
				.license(new License().name("MIT").url("https://opensource.org/licenses/MIT")))
			.components(new Components()
				.addSecuritySchemes("bearer",
						new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
				.addSecuritySchemes("systemKey",
						new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("mlas_…")
							.description("The key of a connected system, for /api/requests")))
			.addSecurityItem(new SecurityRequirement().addList("bearer"));
	}
}
