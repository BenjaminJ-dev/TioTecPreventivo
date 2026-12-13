INSERT INTO preguntas (id, texto, orden)
SELECT * FROM (VALUES
    (1, '¿Realizas copias de seguridad de tus archivos importantes?', 1),
    (2, '¿Mantienes actualizado tu teléfono y sus aplicaciones?', 2),
    (3, '¿Usas una contraseña o método adicional de verificación en tus cuentas?', 3),
    (4, '¿Tienes actualizado un correo o teléfono para recuperar tus cuentas?', 4)) AS base(id, texto, orden)
WHERE NOT EXISTS (SELECT 1 FROM preguntas p WHERE p.id = base.id);

INSERT INTO recomendaciones (id, pregunta_id, texto)
SELECT * FROM (VALUES
    (0, 1, 'Activa una copia de seguridad automática para tus archivos importantes.'),
    (1, 2, 'Busca las actualizaciones pendientes del sistema y de tus aplicaciones.'),
    (2, 3, 'Activa la verificación en dos pasos en tus cuentas importantes.'),
    (3, 4, 'Revisa que las opciones de recuperación de tus cuentas estén actualizadas.')
) AS base(id, pregunta_id, texto)
WHERE NOT EXISTS (SELECT 1 FROM recomendaciones r WHERE r.id = base.id);

ALTER TABLE acciones_usuario ADD CONSTRAINT IF NOT EXISTS fk_accion_recomendacion
    FOREIGN KEY (id) REFERENCES recomendaciones(id);
