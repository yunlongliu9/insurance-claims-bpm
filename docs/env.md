# Development environment

The supported local setup is Docker Compose; see [the repository README](../README.md) for startup, deployment, ports, and testing. Docker supplies Java 17/Maven for Quarkus and runs PostgreSQL, Artemis, and CIB seven. No separate ActiveMQ, H2, Hibernate, Esper, document-agent checkout, or `.env` is required. The BPMN/DMN/form resources must be deployed to CIB seven after the services start.

Older iteration notes describe experiments and are not current setup instructions.
