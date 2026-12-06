# Architecture Diagram

Application delivery is managed by GitHub Actions. Infrastructure and
application releases are separate: hosts, databases, DNS, firewall rules,
Nginx, and TLS are provisioned and maintained out of band. Mobile store
workflows are separate from web and backend deployment.

## Application Architecture

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
```mermaid
flowchart TD
    subgraph aInputs["Change and operator inputs"]
        aPR["Reviewed pull request"]
        aChecks["PR validation"]
        aDevelop["develop branch"]
        aRelease["release branch"]
        aMain["main branch"]
        aOperator["Authorized workflow operator"]
        aGitHubConfig["GitHub Environment settings"]
        aProdApproval["Protected production Environment"]
    end
    subgraph aTest["Pre-provisioned test environment"]
        aTestHost["Ubuntu host and Nginx"]
        aTestDb[("MySQL bingotest")]
        aTestDns["Test DNS records"]
        aTestUrls["HTTP site admin and API"]
    end
    subgraph aProd["Pre-provisioned production environment"]
        aProdHost["Ubuntu host and Nginx"]
        aProdDb[("Production MySQL bingo")]
        aProdDns["Production DNS records"]
        aProdTls["TLS configuration"]
        aProdUrls["HTTPS site admin and API"]
    end
    subgraph aWebRelease["Backend and web application release"]
        aDeployWorkflow["Build and Deploy Bingo"]
        aTestDeploy["Test deployment"]
        aProdDeploy["Production deployment"]
    end
    subgraph aMobile["Mobile store release"]
        aTestMobile["Main upload using test API"]
        aProdMobile["Main upload using production API"]
        aTestTracks["Play internal track or TestFlight"]
        aProvenance["Successful release provenance"]
        aStoreApproval["Production store approval Environment"]
        aStorePromotion["Production promotion or submission"]
        aProductionStores["Google Play production or App Store review"]
    end

    aPR -->|"runs checks before merge"| aChecks
    aChecks -->|"permits merge"| aDevelop
    aDevelop -->|"approved promotion"| aRelease
    aRelease -->|"approved promotion"| aMain
    aDevelop -->|"push automatically selects test"| aDeployWorkflow
    aMain -->|"confirmed manual dispatch selects production"| aDeployWorkflow
    aGitHubConfig --> aDeployWorkflow
    aDeployWorkflow -->|"develop branch"| aTestDeploy
    aDeployWorkflow -->|"main branch"| aProdDeploy
    aProdApproval --> aProdDeploy
    aOperator --> aDeployWorkflow

    aTestHost --> aTestDb
    aTestHost --> aTestUrls
    aTestDns --> aTestUrls
    aTestDeploy -->|"SSH deploy"| aTestHost

    aProdHost --> aProdDb
    aProdDns --> aProdTls
    aProdHost --> aProdTls
    aProdTls --> aProdUrls
    aProdDeploy -->|"SSH deploy"| aProdHost

    aMain -.->|"manual dispatch"| aTestMobile
    aMain -.->|"manual dispatch with HTTPS API"| aProdMobile
    aTestMobile --> aTestTracks
    aProdMobile --> aTestTracks
    aProdMobile --> aProvenance
    aProvenance --> aStorePromotion
    aStoreApproval --> aStorePromotion
    aStorePromotion --> aProductionStores
```

### Deployment sequence

| Lane | Flow |
|---|---|
| Test prerequisites | Provision the host, local MySQL, Nginx, DNS, and firewall out of band. Configure the GitHub `test` Environment with test-only hosts, credentials, origins, and URLs. |
| Test application | Every push to `develop` runs `.github/workflows/deploy.yml`; it validates settings, builds components changed in the pushed commit range, and deploys over SSH. Test uses schema `bingotest`, API port `8091`, and HTTP origins. Manual dispatch remains available for targeted redeployments. |
| Production prerequisites | Maintain the production host, database, DNS, firewall, Nginx, and TLS out of band. Configure the GitHub `production` Environment with production-only settings and required reviewers. |
| Production application | Manually dispatch from `main`, explicitly confirm production, and approve the protected Environment. Production uses schema `bingo`, API port `8081`, HTTPS, and verified database TLS. |
| Mobile testing | Manually dispatch Android internal testing or iOS TestFlight from `main`; the default backend is `http://api.test.bakaroo.com`. |
| Mobile production | Dispatch mobile uploads from `main` with `https://api.bingo.bakaroo.com`. Android promotion and iOS App Store submission verify provenance and require their production Environment approvals. |

The application workflows do not create or modify infrastructure, migrate
production data, create production database accounts, or update DNS. Keep the
production database target unchanged until the target, app user, grants,
credentials, migration, and rollback plan are explicitly verified.

### Technology Stack Summary

| Layer | Technology | Version | Purpose |
|---|---|---|---|
| CI and deployment | GitHub Actions | Workflow managed | PR checks, builds, SSH deployments, and manual store workflows |
| Test host | Ubuntu, Nginx, MySQL | Ubuntu 24.04, MySQL 8 | HTTP test site and backend with local database |
| Production host | Ubuntu, Nginx, MySQL | Ubuntu 24.04, MySQL 8 | HTTPS production services and selected production database |
| Backend | Java, Spring Boot, Maven | Java 25, Spring Boot 4.1.1 | REST and WebSocket API |
| Admin | React, TypeScript, Vite | React 18, TypeScript 5, Node 22.22.0 | Admin single-page application |
| Public website | Astro, TypeScript | Astro 5, Node 22.22.0 | Public website |
| Mobile | Flutter and Fastlane | Flutter 3.47.7, Fastlane 2.241.1 | Android and iOS store artifacts and promotion |
| DNS and TLS | Existing provider and Nginx | Managed out of band | Host records and public HTTPS |

## Component Relationships

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
```mermaid
flowchart LR
    subgraph cValidation["Change validation"]
        cPRChecks["PR validation pipeline"]
        cMerged["Merged branch commit"]
        cDetector["Changed component detector"]
        cConfig["Deployment config validator"]
    end
    subgraph cBuild["Application build"]
        cMaven["Maven backend build"]
        cAdminBuild["Node Admin build"]
        cSiteBuild["Node website build"]
    end
    subgraph cDelivery["Secure delivery"]
        cOperator["Authorized workflow operator"]
        cWorkflow["Manual GitHub deploy workflow"]
        cBackendDeploy["Backend deploy script"]
        cFrontendDeploy["Frontend deploy script"]
        cSSH["SSH transport"]
        cEnvironment["GitHub Environment gate"]
    end
    subgraph cRuntime["Pre-provisioned host runtime"]
        cHost["Ubuntu environment host"]
        cNginx["Nginx routing"]
        cApi["Spring Boot API"]
        cStatic["Admin and site roots"]
        cDatabase[("Environment MySQL schema")]
    end
    subgraph cMobile["Mobile store controls"]
        cFlutter["Flutter build and signing"]
        cUpload["Fastlane upload"]
        cManifest["Release provenance artifact"]
        cVerify["Production provenance check"]
        cStore["Play or App Store"]
    end

    cPRChecks -->|"required before merge"| cMerged
    cMerged --> cOperator
    cOperator --> cWorkflow
    cWorkflow --> cEnvironment
    cEnvironment --> cDetector
    cDetector --> cConfig
    cConfig --> cMaven
    cConfig --> cAdminBuild
    cConfig --> cSiteBuild
    cMaven --> cBackendDeploy
    cAdminBuild --> cFrontendDeploy
    cSiteBuild --> cFrontendDeploy
    cBackendDeploy --> cSSH
    cFrontendDeploy --> cSSH
    cSSH --> cHost
    cHost --> cNginx
    cNginx --> cApi
    cNginx --> cStatic
    cApi --> cDatabase

    cFlutter --> cUpload
    cUpload --> cManifest
    cManifest --> cVerify
    cVerify --> cStore
```

### Component Inventory

| Component | Layer | Type | Responsibility |
|---|---|---|---|
| PR validation pipeline | Validation | GitHub Actions workflow | Tests proposed changes before merge |
| Build and Deploy Bingo | Delivery | GitHub Actions workflow | Automatically deploys changed applications from `develop`; manually deploys selected applications to test or confirmed production |
| Changed component detector | Validation | Python script | Limits builds and deployments to changed components |
| Deployment config validator | Validation | Python script | Checks environment-specific origins, bootstrap, and email settings |
| Maven backend build | Build | Maven | Produces the Spring Boot JAR |
| Admin and website builds | Build | Node toolchains | Produce static deployment artifacts |
| Backend deploy script | Delivery | Bash and SSH | Validates runtime configuration, preflights migrations, deploys and health-checks the JAR |
| Frontend deploy script | Delivery | Bash and SSH | Preflights public URLs and replaces selected static roots with backups |
| Nginx | Runtime | Reverse proxy and static server | Serves public origins and proxies API traffic to loopback |
| Spring Boot API | Runtime | Java service | Serves REST and WebSocket requests |
| MySQL schema | Data | MySQL database | Stores test `bingotest` or production `bingo` data |
| Mobile upload workflows | Release | Flutter and Fastlane | Builds and uploads internal testing or TestFlight artifacts |
| Release provenance check | Release gate | Python verification | Rejects test-backend builds from production promotion or submission |
