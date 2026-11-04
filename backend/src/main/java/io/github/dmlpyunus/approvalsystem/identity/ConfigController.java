package io.github.dmlpyunus.approvalsystem.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Configuration", description = "What a screen needs to know before anyone has logged in")
@RestController
@RequestMapping("/api/config")
class ConfigController {

	private final boolean demo;

	ConfigController(@Value("${app.demo.enabled}") boolean demo) {
		this.demo = demo;
	}

	@Operation(summary = "How this installation runs",
			description = "Open to everyone, also before login. demo is true while the demo data is on: the demo "
					+ "people exist, and their one-time codes can be shown on screen.")
	@GetMapping
	AppConfig appConfig() {
		return new AppConfig(demo);
	}

	record AppConfig(boolean demo) {
	}
}
