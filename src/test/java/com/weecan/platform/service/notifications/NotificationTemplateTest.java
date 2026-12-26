package com.weecan.platform.service.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class NotificationTemplateTest {
    @Test
    void rendersValuesLiterally() {
        assertThat(NotificationService.render("سلام {{name}}، کد {{code}}", Map.of("name", "سارا", "code", "$12")))
                .isEqualTo("سلام سارا، کد $12");
    }

    @Test
    void rejectsMissingOrMalformedVariables() {
        assertThatThrownBy(() -> NotificationService.render("{{name}}", Map.of())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> NotificationService.render("{{name}", Map.of())).isInstanceOf(ResponseStatusException.class);
    }
}
