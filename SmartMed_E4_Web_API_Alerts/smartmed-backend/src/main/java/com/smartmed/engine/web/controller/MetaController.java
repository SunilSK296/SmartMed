package com.smartmed.engine.web.controller;

import com.smartmed.config.AppProperties;
import com.smartmed.engine.daa.priority.Criticality;
import com.smartmed.engine.os.events.StockEventType;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.security.Role;
import java.util.Arrays;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/meta")
@PreAuthorize("isAuthenticated()")
public class MetaController {

    private final AppProperties props;

    public MetaController(AppProperties props) {
        this.props = props;
    }

    @GetMapping
    public Dtos.Meta meta() {
        return new Dtos.Meta(props.departments(), Arrays.stream(Criticality.values()).map(Enum::name).toList(),
                Arrays.stream(Role.values()).map(Enum::name).toList(),
                Arrays.stream(StockEventType.values()).map(Enum::name).toList());
    }
}
