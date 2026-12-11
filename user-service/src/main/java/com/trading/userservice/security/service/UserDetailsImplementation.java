package com.trading.userservice.security.service;

import com.trading.userservice.entity.AccountStatus;
import com.trading.userservice.entity.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import java.util.Collection;
import java.util.List;


public class UserDetailsImplementation implements UserDetails {
    User user;
    public UserDetailsImplementation(User user){
        this.user = user;
    }
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }
    public User getUser() {return this.user;}
    public String getUserId() {
        return user.getUserId();
    }
    public String getEmail() {
        return user.getEmail();
    }
    @Override
    public String getPassword() {
        return user.getPassword();
    }

    @Override
    public String getUsername() {
        return user.getUsername();
    }

    @Override
    public boolean isEnabled() {
        return user.getAccountStatus() == AccountStatus.ACTIVE;
    }

    @Override
    public boolean isAccountNonLocked() {
        return user.getAccountStatus() != AccountStatus.BLOCKED
                && user.getAccountStatus() != AccountStatus.SUSPENDED;
    }

    @Override
    public boolean isAccountNonExpired() {
        return user.getAccountStatus() != AccountStatus.CLOSED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }
}