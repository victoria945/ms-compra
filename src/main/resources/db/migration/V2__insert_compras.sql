-- Compras iniciales y su detalle
INSERT INTO compra (id, proveedor_rut, proveedor_nombre, proveedor_contacto, fecha_compra, costo_transporte, total_productos, total_compra, estado_compra, usuario_rut, notas)
SELECT 1, '76123456-7', 'Insumos y Pastelería del Sur SpA', 'ventas@pasteleria-sur.cl', NOW(), 15000.00, 230000.00, 245000.00, 'RECIBIDA', '12345678-5', 'Compra inicial de stock recibida'
WHERE NOT EXISTS (SELECT 1 FROM compra WHERE id = 1);

INSERT INTO detalle_compra (compra_id, codigo_pastel, nombre_producto, cantidad, precio_unitario, subtotal)
SELECT 1, 'PAS-001', 'Torta Tres Leches', 10, 8500.00, 85000.00
WHERE NOT EXISTS (SELECT 1 FROM detalle_compra WHERE compra_id = 1 AND codigo_pastel = 'PAS-001');

INSERT INTO detalle_compra (compra_id, codigo_pastel, nombre_producto, cantidad, precio_unitario, subtotal)
SELECT 1, 'PAS-002', 'Kuchen de Frambuesa', 10, 6000.00, 60000.00
WHERE NOT EXISTS (SELECT 1 FROM detalle_compra WHERE compra_id = 1 AND codigo_pastel = 'PAS-002');

INSERT INTO detalle_compra (compra_id, codigo_pastel, nombre_producto, cantidad, precio_unitario, subtotal)
SELECT 1, 'PAS-003', 'Pie de Limón', 10, 5500.00, 55000.00
WHERE NOT EXISTS (SELECT 1 FROM detalle_compra WHERE compra_id = 1 AND codigo_pastel = 'PAS-003');

INSERT INTO detalle_compra (compra_id, codigo_pastel, nombre_producto, cantidad, precio_unitario, subtotal)
SELECT 1, 'PAS-005', 'Berlines Rellenos Pack x4', 10, 3000.00, 30000.00
WHERE NOT EXISTS (SELECT 1 FROM detalle_compra WHERE compra_id = 1 AND codigo_pastel = 'PAS-005');

INSERT INTO compra (id, proveedor_rut, proveedor_nombre, proveedor_contacto, fecha_compra, costo_transporte, total_productos, total_compra, estado_compra, usuario_rut, notas)
SELECT 2, '76987654-3', 'Repostería Artesanal Andina Ltda', 'pedidos@andina.cl', NOW(), 10000.00, 72000.00, 82000.00, 'PENDIENTE', '11111111-1', 'Pedido pendiente de recepción'
WHERE NOT EXISTS (SELECT 1 FROM compra WHERE id = 2);

INSERT INTO detalle_compra (compra_id, codigo_pastel, nombre_producto, cantidad, precio_unitario, subtotal)
SELECT 2, 'PAS-004', 'Cheesecake de Maracuyá', 10, 7200.00, 72000.00
WHERE NOT EXISTS (SELECT 1 FROM detalle_compra WHERE compra_id = 2 AND codigo_pastel = 'PAS-004');
