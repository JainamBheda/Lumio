package com.lumio.feedback.api;
import java.util.UUID;import org.springframework.stereotype.Service;import com.lumio.feedback.CandidateFeedbackRepository;
@Service public class FeedbackAnalyticsService{private final CandidateFeedbackRepository feedback;public FeedbackAnalyticsService(CandidateFeedbackRepository f){feedback=f;}public long byUser(UUID user){return feedback.countByUserId(user);}public long total(){return feedback.count();}}
