package com.lumio.jobs.domain;

import java.util.regex.Pattern;

/** Recognises listings a candidate in India can take, for sources limited to Indian openings. */
public final class IndiaLocations {

	private static final Pattern INDIA = Pattern.compile("(?i)\\b(india|bengaluru|bangalore|hyderabad|secunderabad|pune|mumbai|"
			+ "navi mumbai|thane|gurgaon|gurugram|noida|delhi|chennai|kolkata|ahmedabad|jaipur|kochi|cochin|"
			+ "trivandrum|thiruvananthapuram|coimbatore|indore|chandigarh|mohali|nagpur|vadodara|surat|lucknow|"
			+ "bhubaneswar|visakhapatnam|mysuru|mysore|bhopal|vijayawada|guntur|tirupati|warangal|nashik|madurai|tiruchirappalli|trichy|vellore|"
			+ "erode|tiruppur|mangaluru|mangalore|hubballi|hubli|belagavi|faridabad|ghaziabad|greater noida|"
			+ "kanpur|varanasi|prayagraj|agra|meerut|dehradun|haridwar|roorkee|ludhiana|jalandhar|amritsar|panchkula|jodhpur|"
			+ "udaipur|rajkot|gandhinagar|jamnagar|guwahati|patna|ranchi|jamshedpur|raipur|bhilai|cuttack|rourkela|siliguri|"
			+ "durgapur|kozhikode|calicut|thrissur|kottayam|puducherry|pondicherry|panaji|jabalpur|gwalior|ujjain|aurangabad|"
			+ "kolhapur|solapur|hosur|sriperumbudur|manesar|bhiwadi|sonipat|panipat|karnataka|maharashtra|telangana|tamil nadu|"
			+ "haryana|gujarat|kerala|rajasthan|uttar pradesh|madhya pradesh|andhra pradesh|west bengal|odisha|jharkhand|"
			+ "chhattisgarh|uttarakhand|himachal pradesh|assam|bihar)\\b");

	/** Regions that include India, as job feeds write them for remote roles. */
	private static final Pattern OPEN_REGION = Pattern.compile("(?i)\\b(anywhere|worldwide|global|apac|asia)\\b");

	private IndiaLocations() {
	}

	public static boolean matches(String location) {
		return location != null && INDIA.matcher(location).find();
	}

	/**
	 * An Indian location, or a remote role whose stated hiring region includes India.
	 * A remote role limited to another country ("US Only") is not open.
	 */
	public static boolean openToIndia(String location, String workMode) {
		return matches(location)
				|| ("REMOTE".equals(workMode) && location != null && OPEN_REGION.matcher(location).find());
	}
}
