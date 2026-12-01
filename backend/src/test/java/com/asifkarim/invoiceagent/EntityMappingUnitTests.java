package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.audit.AuditLogRepository;
import com.asifkarim.invoiceagent.user.User;
import com.asifkarim.invoiceagent.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class EntityMappingUnitTests {

    @Test
    void userNormalizesEmailToLowercase() {
        User user = new User();
        user.setEmail("  Alice.Example@Company.COM ");
        user.setFullName("Alice Example");
        user.setPasswordHash("hashed");
        user.setRole(UserRole.USER);

        assertThat(user.getEmail()).isEqualTo("alice.example@company.com");
    }

    @Test
    void auditLogRepositoryDoesNotExposeDeleteMethods() {
        Set<String> methodNames = Arrays.stream(AuditLogRepository.class.getMethods())
            .map(Method::getName)
            .collect(Collectors.toSet());

        assertThat(methodNames)
            .contains("save", "findById", "findAll")
            .noneMatch(name -> name.startsWith("delete"));
    }

    @Test
    void flywayMigrationsContainAllSchemaTablesAndSeedCategories() throws Exception {
        String v1 = new ClassPathResource("db/migration/V1__initial_schema.sql")
            .getContentAsString(StandardCharsets.UTF_8);
        String v2 = new ClassPathResource("db/migration/V2__seed_categories.sql")
            .getContentAsString(StandardCharsets.UTF_8);

        for (String table : new String[] {
            "users", "refresh_tokens", "categories", "invoices", "invoice_data",
            "line_items", "validation_results", "agent_runs", "corrections",
            "monthly_reports", "audit_log"
        }) {
            assertThat(v1).contains("CREATE TABLE " + table + " ");
        }

        for (String category : new String[] {
            "Travel", "Software and Subscriptions", "Office Supplies", "Utilities",
            "Professional Services", "Marketing", "Meals and Entertainment",
            "Equipment", "Rent", "Other"
        }) {
            assertThat(v2).contains("'" + category + "'");
        }
    }
}
