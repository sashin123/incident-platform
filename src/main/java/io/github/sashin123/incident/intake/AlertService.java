package io.github.sashin123.incident.intake;


import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertRepository;
import org.springframework.stereotype.Service;

@Service
public class AlertService {

    private final AlertRepository alertRepository;

    public AlertService(AlertRepository alertRepository) {
        this.alertRepository = alertRepository;
    }

    public Alert receive(AlertRequest request){
        Alert alert = new Alert(request.host(), request.alertType(), request.message(), request.severity(), request.timestamp());

        return alertRepository.save(alert);
    }
}
