package io.github.dmlpyunus.approvalsystem;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** API description for Swagger UI, with an Authorize button for bearer tokens. */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

	@Bean
	OpenAPI openApi() {
		return new OpenAPI()
			.info(new Info()
				.title("Multi-Level Approval System")
				.description("A multi-party approval gate, shown on a stock trading demo. "
						+ "Log in with POST /api/auth/login (demo users: password 'demo'), "
						+ "then use Authorize with the returned access token.")
				.version("v1")
				.license(new License().name("MIT").url("https://opensource.org/licenses/MIT")))
			.components(new Components().addSecuritySchemes("bearer",
					new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
			.addSecurityItem(new SecurityRequirement().addList("bearer"));
	}
}
