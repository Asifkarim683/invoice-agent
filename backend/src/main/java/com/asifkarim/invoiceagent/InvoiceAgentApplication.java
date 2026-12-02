package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.config.AppAgentProperties;
import com.asifkarim.invoiceagent.config.AppSecurityProperties;
import com.asifkarim.invoiceagent.config.AppStorageProperties;
import com.asifkarim.invoiceagent.config.AppWorkflowProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({
    AppSecurityProperties.class,
    AppStorageProperties.class,
    AppAgentProperties.class,
    AppWorkflowProperties.class
})
public class InvoiceAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(InvoiceAgentApplication.class, args);
    }
}
