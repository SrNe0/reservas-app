-- Cuenta que recibe lo creado antes de que existieran los usuarios; solo se crea si hay algo que asignar.
-- Su "email" no lleva @, así que nadie puede registrarlo, y el hash no corresponde a ninguna contraseña.
INSERT INTO usuario (email, password_hash, nombre, rol)
SELECT 'cuenta-heredada', '!', 'Cuenta heredada', 'NEGOCIO'
WHERE EXISTS (SELECT 1 FROM negocio WHERE propietario_id IS NULL)
   OR EXISTS (SELECT 1 FROM reserva WHERE cliente_id IS NULL);

UPDATE negocio
SET propietario_id = (SELECT id FROM usuario WHERE email = 'cuenta-heredada')
WHERE propietario_id IS NULL;

UPDATE reserva
SET cliente_id = (SELECT id FROM usuario WHERE email = 'cuenta-heredada')
WHERE cliente_id IS NULL;

ALTER TABLE negocio ALTER COLUMN propietario_id SET NOT NULL;
ALTER TABLE reserva ALTER COLUMN cliente_id SET NOT NULL;
