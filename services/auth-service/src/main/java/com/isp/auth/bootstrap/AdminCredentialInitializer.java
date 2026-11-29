package com.isp.auth.bootstrap;

import com.isp.auth.config.AuthProperties;
import com.isp.auth.domain.Credential;
import com.isp.auth.repo.CredentialRepository;
import com.isp.common.contract.BootstrapIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Creates the credential for the seeded "admin" user (user-service migration V3) on first start. */
@Component
public class AdminCredentialInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminCredentialInitializer.class);

    private final CredentialRepository credentials;
    private final PasswordEncoder encoder;
    private final AuthProperties props;

    public AdminCredentialInitializer(CredentialRepository credentials, PasswordEncoder encoder, AuthProperties props) {
        this.credentials = credentials;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!credentials.existsById(BootstrapIds.ADMIN_USER_ID)) {
            credentials.save(new Credential(BootstrapIds.ADMIN_USER_ID, "admin",
                    encoder.encode(props.adminPassword()), true));
            log.warn("Bootstrap administrator 'admin' created with the initial password from configuration. "
                    + "It must be changed at first login.");
        }
    }
}
