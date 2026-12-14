FROM swipl:9.2.9
RUN apt-get update && apt-get install -y --no-install-recommends python3 python3-pip python3-venv && rm -rf /var/lib/apt/lists/*
WORKDIR /bot
COPY requirements.txt .
RUN python3 -m venv /opt/venv && /opt/venv/bin/pip install --no-cache-dir -r requirements.txt
ENV PATH="/opt/venv/bin:$PATH"
COPY src ./src
COPY morph ./morph
COPY config ./config
CMD ["swipl", "-q", "-s", "src/main.pl"]
