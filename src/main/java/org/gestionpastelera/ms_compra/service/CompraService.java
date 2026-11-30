package org.gestionpastelera.ms_compra.service;

import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.gestionpastelera.ms_compra.client.CatalogoClient;
import org.gestionpastelera.ms_compra.client.InventarioClient;
import org.gestionpastelera.ms_compra.client.dto.PastelClientResponse;
import org.gestionpastelera.ms_compra.client.dto.RegistrarLoteClientRequest;
import org.gestionpastelera.ms_compra.dto.request.CompraRequest;
import org.gestionpastelera.ms_compra.dto.request.DetalleCompraRequest;
import org.gestionpastelera.ms_compra.dto.response.CompraResponse;
import org.gestionpastelera.ms_compra.dto.response.DetalleCompraResponse;
import org.gestionpastelera.ms_compra.enums.EstadoCompra;
import org.gestionpastelera.ms_compra.event.SqsEventPublisher;
import org.gestionpastelera.ms_compra.mapper.CompraMapper;
import org.gestionpastelera.ms_compra.model.Compra;
import org.gestionpastelera.ms_compra.model.DetalleCompra;
import org.gestionpastelera.ms_compra.repository.CompraRepository;
import org.gestionpastelera.ms_compra.repository.DetalleCompraRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class CompraService {

    private static final int DEFAULT_DIAS_VENCIMIENTO = 7;

    private final CompraRepository compraRepository;
    private final CompraMapper compraMapper;
    private final DetalleCompraRepository detalleCompraRepository;
    private final InventarioClient inventarioClient;
    private final CatalogoClient catalogoClient;
    private final SqsEventPublisher sqsEventPublisher;

    private static final Pattern MESSAGE_PATTERN = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]*)\"");

    @Transactional(readOnly = true)
    public List<CompraResponse> listarCompras(EstadoCompra estado) {
        List<Compra> compras;
        if (estado != null) {
            compras = compraRepository.findByEstadoCompra(estado);
        } else {
            compras = compraRepository.findAll();
        }
        return compraMapper.toResponseList(compras);
    }

    @Transactional(readOnly = true)
    public CompraResponse obtenerCompraPorId(Long id) {
        Compra compra = compraRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la orden de compra con ID: " + id));
        return compraMapper.toResponse(compra);
    }

    @Transactional(readOnly = true)
    public List<CompraResponse> obtenerComprasPorProveedor(String proveedorRut) {
        List<Compra> compras = compraRepository.findByProveedorRut(proveedorRut);
        return compraMapper.toResponseList(compras);
    }

    @Transactional
    public CompraResponse crearCompra(CompraRequest request, String usuarioRut) {
        List<String> codigos = request.getDetalles().stream()
                .map(d -> d.getCodigoPastel().trim())
                .distinct()
                .toList();

        Map<String, PastelClientResponse> pastelesCatalogo = consultarCatalogoBulk(codigos, true);

        BigDecimal costoTransporte = request.getCostoTransporte() != null
                ? request.getCostoTransporte()
                : BigDecimal.ZERO;

        BigDecimal totalProductos = BigDecimal.ZERO;
        List<DetalleCompra> detalles = new ArrayList<>();

        // Calcula subtotales y total usando el catálogo oficial
        for (DetalleCompraRequest detReq : request.getDetalles()) {
            String codigo = detReq.getCodigoPastel().trim();
            PastelClientResponse pastel = pastelesCatalogo.get(codigo);
            if (pastel == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "El producto con código '" + codigo + "' no existe en el catálogo");
            }

            BigDecimal subtotal = detReq.getPrecioUnitario().multiply(BigDecimal.valueOf(detReq.getCantidad()));
            totalProductos = totalProductos.add(subtotal);

            String nombreOficial = (pastel.getNombre() != null && !pastel.getNombre().isBlank())
                    ? pastel.getNombre()
                    : detReq.getNombreProducto().trim();

            DetalleCompra detalle = DetalleCompra.builder()
                    .codigoPastel(codigo)
                    .nombreProducto(nombreOficial)
                    .cantidad(detReq.getCantidad())
                    .precioUnitario(detReq.getPrecioUnitario())
                    .subtotal(subtotal)
                    .build();
            detalles.add(detalle);
        }

        BigDecimal totalCompra = totalProductos.add(costoTransporte);

        Compra compra = Compra.builder()
                .proveedorRut(request.getProveedorRut().trim().toUpperCase())
                .proveedorNombre(request.getProveedorNombre().trim())
                .proveedorContacto(request.getProveedorContacto() != null ? request.getProveedorContacto().trim() : null)
                .fechaCompra(LocalDateTime.now())
                .costoTransporte(costoTransporte)
                .totalProductos(totalProductos)
                .totalCompra(totalCompra)
                .estadoCompra(EstadoCompra.PENDIENTE)
                .usuarioRut(usuarioRut)
                .notas(request.getNotas() != null ? request.getNotas().trim() : null)
                .build();

        for (DetalleCompra detalle : detalles) {
            compra.addDetalle(detalle);
        }

        Compra compraGuardada = compraRepository.save(compra);

        return compraMapper.toResponse(compraGuardada);
    }

    @Transactional
    public CompraResponse actualizarEstado(Long id, EstadoCompra nuevoEstado) {
        Compra compra = compraRepository.findByIdConLock(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la orden de compra con ID: " + id));

        if (compra.getEstadoCompra() == nuevoEstado) {
            return compraMapper.toResponse(compra);
        }

        if (compra.getEstadoCompra() != EstadoCompra.PENDIENTE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.format(
                    "No se permite cambiar el estado de una compra en estado %s a %s",
                    compra.getEstadoCompra(),
                    nuevoEstado
            ));
        }

        compra.setEstadoCompra(nuevoEstado);
        Compra compraActualizada = compraRepository.save(compra);

        // Registra lotes en inventario de forma atómica usando diasVencimiento real del catálogo
        if (nuevoEstado == EstadoCompra.RECIBIDA) {
            List<String> codigos = compraActualizada.getDetalles().stream()
                    .map(DetalleCompra::getCodigoPastel)
                    .distinct()
                    .toList();
            Map<String, PastelClientResponse> pastelesCatalogo = consultarCatalogoBulk(codigos, false);

            LocalDate hoy = LocalDate.now();
            List<RegistrarLoteClientRequest> lotesRequest = new ArrayList<>(compraActualizada.getDetalles().size());
            List<Map<String, Object>> detallesResumen = new ArrayList<>();

            for (DetalleCompra detalle : compraActualizada.getDetalles()) {
                PastelClientResponse pastel = pastelesCatalogo.get(detalle.getCodigoPastel());
                int diasVencimiento = (pastel != null && pastel.getDiasVencimiento() != null && pastel.getDiasVencimiento() > 0)
                        ? pastel.getDiasVencimiento()
                        : DEFAULT_DIAS_VENCIMIENTO;
                LocalDate fechaVencimiento = hoy.plusDays(diasVencimiento);

                lotesRequest.add(RegistrarLoteClientRequest.builder()
                        .codigoPastel(detalle.getCodigoPastel())
                        .nombrePastel(detalle.getNombreProducto())
                        .cantidad(detalle.getCantidad())
                        .compraId(compraActualizada.getId())
                        .fechaVencimiento(fechaVencimiento)
                        .build());

                Map<String, Object> detMap = new LinkedHashMap<>();
                detMap.put("codigoPastel", detalle.getCodigoPastel());
                detMap.put("nombreProducto", detalle.getNombreProducto());
                detMap.put("cantidad", detalle.getCantidad());
                detMap.put("precioUnitario", detalle.getPrecioUnitario());
                detMap.put("subtotal", detalle.getSubtotal());
                detMap.put("fechaVencimiento", fechaVencimiento.toString());
                detallesResumen.add(detMap);
            }

            try {
                inventarioClient.registrarLotesBulk(lotesRequest);
            } catch (FeignException e) {
                throw translateFeignException(e, "registrar lotes por recepción de compra");
            }

            log.info("Compra #{} marcada como RECIBIDA y {} lote(s) registrados atómicamente en ms-inventario",
                    id, lotesRequest.size());

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("compraId", compraActualizada.getId());
            payload.put("proveedorRut", compraActualizada.getProveedorRut());
            payload.put("proveedorNombre", compraActualizada.getProveedorNombre());
            payload.put("totalProductos", compraActualizada.getTotalProductos());
            payload.put("costoTransporte", compraActualizada.getCostoTransporte());
            payload.put("totalCompra", compraActualizada.getTotalCompra());
            payload.put("cantidadLotes", detallesResumen.size());
            payload.put("detalles", detallesResumen);
            sqsEventPublisher.publicarEvento("COMPRA_RECIBIDA", payload);
        }

        return compraMapper.toResponse(compraActualizada);
    }

    @Transactional
    public void eliminarCompra(Long id) {
        Compra compra = compraRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la orden de compra con ID: " + id));

        if (compra.getEstadoCompra() == EstadoCompra.RECIBIDA) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No se puede eliminar una orden de compra que ya fue RECIBIDA");
        }

        compraRepository.delete(compra);
    }

    @Transactional(readOnly = true)
    public List<DetalleCompraResponse> obtenerDetallesPorCompraId(Long compraId) {
        if (!compraRepository.existsById(compraId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la orden de compra con ID: " + compraId);
        }
        List<DetalleCompra> detalles = detalleCompraRepository.findByCompraId(compraId);
        return compraMapper.toDetalleResponseList(detalles);
    }

    private Map<String, PastelClientResponse> consultarCatalogoBulk(List<String> codigos, boolean obligatorio) {
        try {
            List<PastelClientResponse> lista = catalogoClient.obtenerPorCodigosBulk(codigos);
            if (lista == null) {
                return Collections.emptyMap();
            }
            return lista.stream().collect(Collectors.toMap(
                    PastelClientResponse::getCodigoPastel,
                    Function.identity(),
                    (a, b) -> a
            ));
        } catch (FeignException e) {
            if (!obligatorio) {
                log.warn("No se pudo consultar diasVencimiento en ms-catalogo; usando {} días por defecto: {}",
                        DEFAULT_DIAS_VENCIMIENTO, e.getMessage());
                return Collections.emptyMap();
            }
            throw translateFeignException(e, "validar productos en catálogo");
        }
    }

    // Traduce errores de servicios remotos
    private RuntimeException translateFeignException(FeignException e, String operacion) {
        int status = e.status();
        if (status == 404) {
            return new ResponseStatusException(HttpStatus.NOT_FOUND, "Recurso no encontrado al " + operacion);
        }
        if (status == 400 || status == 409) {
            String body = e.contentUTF8();
            if (body != null) {
                Matcher matcher = MESSAGE_PATTERN.matcher(body);
                if (matcher.find()) {
                    return new ResponseStatusException(HttpStatus.BAD_REQUEST, matcher.group(1));
                }
            }
            return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Error al " + operacion + ": " + e.getMessage());
        }
        if (status == 401 || status == 403) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST, "El servicio remoto rechazó la autorización del usuario actual al " + operacion);
        }
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio remoto no está disponible para " + operacion + ": " + e.getMessage());
    }
}
