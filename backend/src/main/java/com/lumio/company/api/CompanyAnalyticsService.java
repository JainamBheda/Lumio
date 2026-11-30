package com.lumio.company.api;
import org.springframework.stereotype.Service;import com.lumio.company.infrastructure.PublicHiringContactRepository;
@Service public class CompanyAnalyticsService{private final PublicHiringContactRepository contacts;public CompanyAnalyticsService(PublicHiringContactRepository c){contacts=c;}public long verifiedContactCount(){return contacts.countByVerifiedAtNotNull();}}
