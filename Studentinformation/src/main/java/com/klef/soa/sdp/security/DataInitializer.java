package com.klef.soa.sdp.security;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.klef.soa.sdp.entity.Student;
import com.klef.soa.sdp.repository.StudentRepository;

/** Creates demo faculty/admin accounts once so JWT/RBAC can be tested immediately. */
@Configuration
public class DataInitializer {

    @Bean
    CommandLineRunner seedSecurityUsers(StudentRepository repository, PasswordEncoder encoder) {
        return args -> {
            createUserIfMissing(repository, encoder,
                    "EduPulse Administrator", "admin@gmail.com", "ADMIN");
            createUserIfMissing(repository, encoder,
                    "EduPulse Faculty", "faculty@gmail.com", "FACULTY");
        };
    }

    private void createUserIfMissing(StudentRepository repository,
                                     PasswordEncoder encoder,
                                     String name,
                                     String email,
                                     String role) {
        if (repository.existsByEmail(email)) {
            return;
        }

        Student user = new Student();
        user.setName(name);
        user.setEmail(email);
        user.setAge(30);
        user.setDepartment("ADMINISTRATION");
        user.setContact("0000000000");
        user.setPassword(encoder.encode(role.equals("ADMIN") ? "admin123" : "faculty123"));
        user.setRole(role);
        user.setSemester(1);
        user.setAcademicYear("2025-2026");
        user.setStatus("ACTIVE");
        repository.save(user);
    }
}
