package io.github.sashin123.incident.intake;


import io.github.sashin123.incident.alert.Alert;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AlertAccepted receive(@Valid @RequestBody AlertRequest request){
        Alert saved = alertService.receive(request);
        return new AlertAccepted(saved.getId(), saved.getStatus());


    }
}
