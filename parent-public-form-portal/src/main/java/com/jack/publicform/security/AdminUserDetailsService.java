package com.jack.publicform.security;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.jack.publicform.model.AdminUser;
import com.jack.publicform.repo.AdminUserRepository;

@Service
public class AdminUserDetailsService implements UserDetailsService {

    private final AdminUserRepository users;
    private final LoginThrottleService throttle;

    public AdminUserDetailsService(AdminUserRepository users, LoginThrottleService throttle) {
        this.users = users;
        this.throttle = throttle;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        String name = username == null ? "" : username.trim();
        if (name.isEmpty() || name.length() > 64) {
            throw new UsernameNotFoundException("Bad credentials");
        }
        AdminUser user = users.findByUsername(name)
                .orElseThrow(() -> new UsernameNotFoundException("Bad credentials"));
        // Expose the lockout through UserDetails so Spring Security raises a proper LockedException
        // (throwing it from here would be wrapped into an InternalAuthenticationServiceException).
        return User.withUsername(user.username())
                .password(user.passwordHash())
                .roles("ADMIN")
                .disabled(!user.enabled())
                .accountLocked(throttle.isLocked(name))
                .build();
    }
}
