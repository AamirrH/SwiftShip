package com.code.prodapp.routingservice.DTOs;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
public class RouteRequestDTO {

    private List<List<Double>> coordinates;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @JsonProperty("alternative_routes")
    private AlternativeRoutes alternativeRoutes;


}
