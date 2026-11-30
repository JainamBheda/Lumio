package com.lumio.auth.api;
import org.springframework.stereotype.Service;import com.lumio.auth.infrastructure.UserAccountRepository;
@Service public class AccountAnalyticsService{private final UserAccountRepository users;public AccountAnalyticsService(UserAccountRepository u){users=u;}public long total(){return users.count();}}
