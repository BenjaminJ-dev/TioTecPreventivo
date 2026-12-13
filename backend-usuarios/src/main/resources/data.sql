MERGE INTO roles (id, nombre, descripcion) KEY (id) VALUES
    (1, 'USUARIO', 'Realiza su evaluación de seguridad y completa sus acciones preventivas.'),
    (2, 'SUPERVISOR', 'Consulta el nivel de riesgo y el progreso de los usuarios asignados.'),
    (3, 'ESPECIALISTA', 'Gestiona las preguntas de evaluación y las recomendaciones preventivas.'),
    (4, 'ADMINISTRADOR', 'Gestiona las cuentas, asigna roles y vincula usuarios con supervisores.');
