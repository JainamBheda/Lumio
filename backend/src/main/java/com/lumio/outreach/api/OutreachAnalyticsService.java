package com.lumio.outreach.api;
import java.util.UUID;import org.springframework.stereotype.Service;import com.lumio.outreach.infrastructure.OutreachDraftRepository;
@Service public class OutreachAnalyticsService{private final OutreachDraftRepository drafts;public OutreachAnalyticsService(OutreachDraftRepository d){drafts=d;}public long count(UUID user){return drafts.findByUserIdOrderByUpdatedAtDesc(user).size();}}
