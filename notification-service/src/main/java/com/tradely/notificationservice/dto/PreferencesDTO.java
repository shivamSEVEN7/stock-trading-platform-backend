package com.tradely.notificationservice.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PreferencesDTO {

    private boolean emailEnabled = true;
    private boolean inappEnabled = true;
    private boolean transactionalEnabled = true;
    private boolean alertsEnabled = true;
    private boolean promotionalEnabled = false;
    private boolean doNotDisturb = false;
}