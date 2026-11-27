package com.lumio.resume.infrastructure;

import java.io.IOException;
import java.io.InputStream;

/** Private binary-object storage boundary used by the resume module. */
public interface ResumeObjectStorage {
	String provider();
	void put(String objectKey, byte[] content, String mimeType) throws IOException;
	InputStream open(String objectKey) throws IOException;
	void delete(String objectKey) throws IOException;
}
