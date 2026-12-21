-- Instante en que se envió el recordatorio de la reserva; NULL mientras no se haya enviado.
-- Evita repetir el aviso si la tarea vuelve a la cola, y se limpia al reprogramar.
ALTER TABLE reserva ADD COLUMN recordatorio_enviado_en TIMESTAMPTZ;
