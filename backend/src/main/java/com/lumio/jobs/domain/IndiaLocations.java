package com.lumio.jobs.domain;

import java.util.regex.Pattern;

/** Recognises listing locations in India, for sources limited to Indian openings. */
public final class IndiaLocations {

	private static final Pattern INDIA = Pattern.compile("(?i)\\b(india|bengaluru|bangalore|hyderabad|secunderabad|pune|mumbai|"
			+ "navi mumbai|thane|gurgaon|gurugram|noida|delhi|chennai|kolkata|ahmedabad|jaipur|kochi|cochin|"
			+ "trivandrum|thiruvananthapuram|coimbatore|indore|chandigarh|mohali|nagpur|vadodara|surat|lucknow|"
			+ "bhubaneswar|visakhapatnam|mysuru|mysore|karnataka|maharashtra|telangana|tamil nadu|haryana)\\b");

	private IndiaLocations() {
	}

	public static boolean matches(String location) {
		return location != null && INDIA.matcher(location).find();
	}
}
