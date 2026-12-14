# Common developer commands. Run `make help` for the list.
.DEFAULT_GOAL := help
.PHONY: help up down logs password test test-backend test-frontend test-postgres check clean

help: ## Show available commands
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN{FS=":.*## "}{printf "  %-15s %s\n", $$1, $$2}'

up: ## Build and start the full stack on http://localhost:8088
	docker compose up --build -d --wait

down: ## Stop the stack (data volumes are kept)
	docker compose down

logs: ## Follow backend and frontend logs
	docker compose logs -f backend frontend

password: ## Print the generated bootstrap admin password
	@docker compose exec backend cat /run/insureai/BOOTSTRAP_PASSWORD

test: test-backend test-frontend ## Run backend and frontend test suites

test-backend: ## Backend unit and API tests (needs Java 21, Maven, pdftotext)
	cd backend && mvn -B -ntp verify

test-frontend: ## Frontend type check, build and tests (needs Node 24)
	cd frontend && npm ci --legacy-peer-deps && npm test

test-postgres: ## PostgreSQL row-level-security test (needs Docker)
	cd backend && mvn -B -ntp -Dtest=PostgresIsolationIT test

check: ## Validate Compose and deployment scripts
	docker compose config -q
	deploy/oracle-cloud/check-release.sh

clean: ## Remove build output
	rm -rf backend/target frontend/dist
