package org.gestionpastelera.ms_compra.client;

import org.gestionpastelera.ms_compra.client.dto.PastelClientResponse;
import org.gestionpastelera.ms_compra.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

@FeignClient(name = "ms-catalogo", url = "${services.catalogo.url}", configuration = FeignConfig.class)
public interface CatalogoClient {

    @PostMapping("/api/v1/catalogo/codigos/bulk")
    List<PastelClientResponse> obtenerPorCodigosBulk(@RequestBody List<String> codigos);
}
