package com.trading.userservice.security.service;

import com.trading.userservice.entity.User;
import com.trading.userservice.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class UserDetailsServiceImplementation implements UserDetailsService {
    @Autowired
    UserRepository userRepo;

    @Override
    public UserDetails loadUserByUsername(String identifier)
            throws UsernameNotFoundException {

        identifier = identifier.trim();
        Optional<User> user;

        if (identifier.contains("@")) {
            user = userRepo.findByEmail(identifier);
        } else if (identifier.matches("^(\\+91)?[6-9][0-9]{9}$")
                || identifier.matches("^91[6-9][0-9]{9}$")) {

            if (identifier.startsWith("+91")) {
                identifier = identifier.substring(3);
            } else if (identifier.startsWith("91") && identifier.length() == 12) {
                identifier = identifier.substring(2);
            }

            identifier = "+91" + identifier;

            user = userRepo.findByPhone(identifier);

        } else {
            user = userRepo.findByUsername(identifier);
        }

        return user
                .map(UserDetailsImplementation::new)
                .orElseThrow(() ->
                        new UsernameNotFoundException("User not found"));
    }
}
