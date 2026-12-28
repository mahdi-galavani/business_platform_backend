package com.weecan.platform.service.identity;

import com.weecan.platform.dao.identity.IdentityQueries;
import java.util.Objects;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/** Loads account credentials for Spring Security's DaoAuthenticationProvider. */
public final class IdentityUserDetailsService implements UserDetailsService {
    private final IdentityQueries queries;

    public IdentityUserDetailsService(IdentityQueries queries) {
        this.queries = Objects.requireNonNull(queries);
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        var accounts = queries.rows("""
                SELECT id, username, password_hash, enabled FROM app_user WHERE username = ?
                """, username);
        if (accounts.size() != 1) throw new UsernameNotFoundException("Invalid credentials");
        Object[] account = accounts.getFirst();
        return new IdentityUserPrincipal(java.util.UUID.fromString((String) account[0]),
                (String) account[1], (String) account[2], Boolean.TRUE.equals(account[3]));
    }
}
