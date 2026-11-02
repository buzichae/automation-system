FROM python:3.11-slim
WORKDIR /app
COPY portal_nlp /app/portal_nlp
COPY seed /app/seed
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
CMD ["python", "-m", "portal_nlp", "evaluate", "--engine", "keyword", "--output", "/output"]
