package ru.foodmanager.api;

import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.springframework.context.annotation.*;
import java.math.BigDecimal;
import java.time.*;

@Configuration
public class ApplicationConfiguration {
    @Bean Clock clock() { return Clock.system(ZoneId.of("Asia/Yekaterinburg")); }
    @Bean SimpleModule decimalStrings() {
        var module = new SimpleModule();
        module.addSerializer(BigDecimal.class, ToStringSerializer.instance);
        return module;
    }
}
