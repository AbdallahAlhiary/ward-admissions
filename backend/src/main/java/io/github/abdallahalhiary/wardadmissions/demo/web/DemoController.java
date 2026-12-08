package io.github.abdallahalhiary.wardadmissions.demo.web;

import io.github.abdallahalhiary.wardadmissions.demo.application.DemoAccount;
import io.github.abdallahalhiary.wardadmissions.demo.application.DemoService;
import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Only present in a demo deployment. {@code GET /api/v1/demo} is public so the sign-in page can list the demo
 * accounts; it never returns the password, which the sign-in page is given by its own configuration.
 */
@RestController
@ConditionalOnProperty(name = "ward-admissions.demo.enabled", havingValue = "true")
public class DemoController {

    private final DemoService demo;

    public DemoController(DemoService demo) {
        this.demo = demo;
    }

    @GetMapping("/api/v1/demo")
    DemoResponse status() {
        DemoService.Status status = demo.status();
        return new DemoResponse(true, status.accounts(), status.lastReset());
    }

    /** Administrator only. Ends every session, including the caller's. */
    @PostMapping("/api/v1/demo/reset")
    ResponseEntity<Void> reset(@AuthenticationPrincipal StaffPrincipal me) {
        demo.resetBy(me.id());
        return ResponseEntity.noContent().build();
    }

    record DemoResponse(
            boolean demo,
            List<DemoAccount> accounts,
            @Nullable Instant lastReset) {}
}
