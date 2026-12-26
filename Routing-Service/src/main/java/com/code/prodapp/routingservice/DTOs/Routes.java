package com.code.prodapp.routingservice.DTOs;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Routes {

    private Summary summary;
    private String geometry;

}
