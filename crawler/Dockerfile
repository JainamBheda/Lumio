# The official image ships Chromium and its system libraries for this exact Playwright version.
FROM mcr.microsoft.com/playwright/python:v1.65.3-noble

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY lumio_crawler ./lumio_crawler

# pwuser is the image's unprivileged user; Chromium keeps its sandbox when not run as root.
USER pwuser
EXPOSE 8090
HEALTHCHECK --interval=30s --timeout=5s CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8090/health')"
CMD ["uvicorn", "lumio_crawler.app:main_app", "--factory", "--host", "0.0.0.0", "--port", "8090"]
