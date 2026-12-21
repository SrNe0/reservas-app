package com.reservas.api.recordatorio;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Las pruebas lo desactivan para llamar al trabajador a mano y no depender del reloj del planificador
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.recordatorios.programacion", havingValue = "true")
class ProgramacionDeRecordatorios {
}
