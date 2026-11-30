package org.gestionpastelera.ms_compra.client.dto;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PastelClientResponse {

    private Long id;
    private String codigoPastel;
    private String nombre;
    private Integer diasVencimiento;
    private Boolean activo;
}
