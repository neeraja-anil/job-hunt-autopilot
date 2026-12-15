package com.jobhunt.ats.scan;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.jobhunt.ats.scan.AtsVocabulary.NamedPattern;

/**
 * A built-in, curated dictionary of tech skills, and the skills a job description names that a resume lacks beyond the
 * profile's ATS vocabulary (CAP-20). Deterministic and free: no network, no model, nothing learned or stored; the same
 * description, resume text and vocabulary always give the same list. Generic: it holds skill names only.
 * <ul>
 * <li>In a description, a skill's term or alias matches as {@link AtsVocabulary#termPattern} does: a whole term,
 * touching no ASCII letter or digit, ignoring case, except for skills flagged case-sensitive, which match only their
 * exact spelling. Skills that are also common English words (Swift, React, Spring…) are case-sensitive or reached only
 * through unambiguous aliases (Express.js); one- and two-letter words such as Go, R or C are never names.</li>
 * <li>The longer name wins across both lists: where vocabulary and dictionary matches overlap, the longest match is
 * kept (equal length: the vocabulary's), and it hides every shorter one it touches. So "React Native" is a skill even
 * when the vocabulary has React, and "Spring" is not counted inside "Spring Boot".</li>
 * <li>A skill is left out when the vocabulary matched one of its names (ignoring case) in the description: it is then
 * in the keyword list. A spelling the vocabulary lacks (Postgres beside a vocabulary PostgreSQL) still shows.</li>
 * <li>A skill is in the resume when any of its names matches the resume text ignoring case, also with a version
 * number right after it (C++17, Python3), or when one of its resume-only short forms (Go for Golang) matches in
 * its exact spelling, touching no hyphen or slash either. Nothing is hidden on the resume side.</li>
 * <li>Gaps come most mentions first, then by term ignoring case.</li>
 * </ul>
 */
final class SkillDictionary {

	/** The dictionary, by area. */
	static final List<Skill> SKILLS = List.of(
			// Languages
			skill("Java"), skill("Python"), skill("JavaScript"), skill("TypeScript"),
			skill("Golang", "Go language", "Go programming").resumeForms("Go"), skill("C++", "CPP"),
			skill("C#", "C Sharp", "CSharp"), skill("C language"), skill("Kotlin"), skill("Scala"), cased("Rust"),
			cased("Ruby"), skill("PHP"), cased("Swift"), skill("Objective-C"), cased("Bash"),
			skill("Shell scripting", "Shell script"), skill("PowerShell"), cased("Dart"), skill("Perl"),
			skill("R language", "R programming"), skill("SQL"), skill("NoSQL"), skill("PL/SQL", "PLSQL"),
			skill("T-SQL", "TSQL"),
			// Frontend and mobile
			cased("React", "React.js", "ReactJS", "Reactjs"), cased("Angular", "AngularJS", "Angularjs"),
			skill("Vue.js", "Vue", "VueJS"),
			skill("Next.js", "NextJS"), cased("Svelte", "SvelteKit"), skill("Redux"), skill("HTML", "HTML5"),
			skill("CSS", "CSS3"), skill("jQuery"), cased("Tailwind CSS", "Tailwind", "TailwindCSS"), cased("Bootstrap"),
			cased("Sass", "SCSS"), skill("Webpack"), skill("RxJS"), skill("WebSockets", "WebSocket"),
			skill("React Native"), cased("Flutter"), skill("SwiftUI"), skill("Android"),
			skill("iOS"),
			// Backend frameworks, APIs, architecture and security
			skill("Spring Boot", "SpringBoot"), cased("Spring"), skill("Spring Cloud"), skill("Spring MVC"),
			skill("Spring WebFlux", "WebFlux"), skill("Spring Security"), skill("Spring Batch"), cased("Hibernate"),
			skill("Quarkus"), skill("Node.js", "NodeJS"), skill("Express.js", "ExpressJS"), skill("NestJS", "Nest.js"),
			skill("Django"), cased("Flask"), skill("FastAPI"), cased("Ruby on Rails", "Rails"), skill("Laravel"),
			skill(".NET", ".NET Core", "dotnet"), skill("ASP.NET", "ASP.NET Core"), skill("gRPC"),
			skill("Protocol Buffers", "Protobuf"), skill("GraphQL"), cased("REST", "REST API", "REST APIs", "Rest API",
			"Rest APIs", "RESTful", "Restful"),
			cased("Swagger", "OpenAPI"), cased("SOAP"), skill("Microservices", "Microservice", "Micro-services"),
			skill("Liquibase"), skill("Flyway"), skill("Jakarta EE", "Java EE", "J2EE"),
			skill("Tomcat", "Apache Tomcat"),
			skill("Nginx"), cased("Maven", "Apache Maven"), skill("Gradle"), skill("OAuth", "OAuth2", "OAuth 2.0"),
			skill("JWT"), skill("CQRS"), skill("Domain-driven design", "DDD"), skill("JPA"), skill("Spring Data JPA"),
			skill("JDBC"), skill("Servlets", "Servlet", "Java Servlets"), skill("JSP", "JavaServer Pages"),
			// Databases and data stores
			skill("PostgreSQL", "Postgres"), skill("MySQL"), skill("MongoDB", "Mongo"), skill("Redis"),
			skill("Cassandra", "Apache Cassandra"), skill("DynamoDB"), skill("Elasticsearch", "Elastic Search"),
			skill("OpenSearch"), skill("SQLite"), skill("MariaDB"),
			skill("SQL Server", "MSSQL", "Microsoft SQL Server"), cased("Oracle Database", "Oracle DB", "Oracle"),
			cased("Snowflake"), skill("BigQuery"), skill("Amazon Redshift", "Redshift"),
			// Messaging, streaming and big data
			skill("Kafka", "Apache Kafka"), skill("Kafka Streams"), skill("RabbitMQ"), skill("Amazon SQS", "SQS"),
			skill("Amazon SNS", "SNS"), skill("Apache Flink", "Flink"), cased("Spark", "Apache Spark"),
			cased("Apache Airflow", "Airflow"), skill("Hadoop", "Apache Hadoop"),
			// Cloud
			skill("AWS", "Amazon Web Services"), skill("Microsoft Azure", "Azure"),
			skill("Google Cloud", "GCP", "Google Cloud Platform"), skill("AWS Lambda"), skill("Amazon EC2", "EC2"),
			skill("Amazon S3", "S3"), skill("Amazon ECS", "ECS"), skill("Amazon EKS", "EKS"),
			skill("Amazon RDS", "RDS"), skill("CloudFormation"), skill("CloudWatch"), skill("API Gateway"),
			skill("Serverless"), skill("Azure DevOps"),
			// DevOps, observability and tools
			skill("Docker"), skill("Docker Compose"), skill("Kubernetes", "K8s"), skill("Terraform"), skill("Ansible"),
			cased("Helm"), skill("Istio"), skill("Prometheus"), skill("Grafana"), skill("Splunk"), skill("Datadog"),
			skill("OpenTelemetry"), skill("Jenkins"), skill("GitHub Actions"), skill("GitLab CI", "GitLab CI/CD"),
			skill("Argo CD", "ArgoCD"), skill("CI/CD", "CICD"), skill("Git"), skill("Linux"), skill("Jira"),
			cased("Postman"),
			// Testing
			skill("JUnit", "JUnit 5"), skill("Mockito"), skill("TestNG"), skill("Selenium"), cased("Cypress"),
			cased("Playwright"), cased("Jest"), skill("Testcontainers"),
			cased("REST Assured", "RestAssured", "Rest-Assured"),
			skill("JMeter", "Apache JMeter"), skill("pytest"), skill("Vitest"), skill("TDD", "Test-driven development"),
			skill("BDD", "Behavior-driven development", "Behaviour-driven development"),
			// Ways of working
			cased("Agile"), skill("Scrum"),
			// Data, analytics and machine learning
			cased("Pandas"), skill("NumPy"), skill("TensorFlow"), skill("PyTorch"), skill("scikit-learn", "sklearn"),
			cased("Tableau"), skill("Power BI", "PowerBI"));

	/** Every name of every skill, in a fixed order. */
	private static final List<Name> NAMES = SKILLS.stream()
		.flatMap(skill -> skill.patterns.entrySet()
			.stream()
			.map(name -> new Name(skill, name.getKey(), name.getValue())))
		.sorted(Comparator.comparing((Name name) -> name.text().toLowerCase(Locale.ROOT)).thenComparing(Name::text))
		.toList();

	/** Longest first, the vocabulary before the dictionary at equal length, then leftmost, then by name. */
	private static final Comparator<Match> LONGEST_FIRST = Comparator
		.comparingInt((Match match) -> match.start() - match.end())
		.thenComparing(match -> match.skill() != null)
		.thenComparingInt(Match::start)
		.thenComparing(Match::name);

	private static final Comparator<Map.Entry<Skill, Integer>> MOST_MENTIONS_THEN_TERM = Comparator
		.comparingInt((Map.Entry<Skill, Integer> mentions) -> -mentions.getValue())
		.thenComparing(mentions -> mentions.getKey().term().toLowerCase(Locale.ROOT));

	private SkillDictionary() {
	}

	/**
	 * The dictionary skills {@code description} names that {@code resumeText} lacks, leaving out everything
	 * {@code vocabulary} matched in it: most mentions first, then term ignoring case. Empty when there is no
	 * description or the resume text has no letters.
	 */
	static List<String> gaps(String description, String resumeText, AtsVocabulary vocabulary) {
		if (description == null || description.isBlank() || resumeText == null
				|| resumeText.codePoints().noneMatch(Character::isLetter)) {
			return List.of();
		}
		List<Match> matches = new ArrayList<>();
		Set<String> vocabularyMatched = new HashSet<>();
		for (NamedPattern name : vocabulary.namedPatterns()) {
			Matcher matcher = name.pattern().matcher(description);
			while (matcher.find()) {
				matches.add(new Match(matcher.start(), matcher.end(), name.name(), null));
				vocabularyMatched.add(name.name().toLowerCase(Locale.ROOT));
			}
		}
		for (Name name : NAMES) {
			Matcher matcher = name.pattern().matcher(description);
			while (matcher.find()) {
				matches.add(new Match(matcher.start(), matcher.end(), name.text(), name.skill()));
			}
		}
		matches.sort(LONGEST_FIRST);
		BitSet taken = new BitSet(description.length());
		Map<Skill, Integer> mentions = new LinkedHashMap<>();
		for (Match match : matches) {
			if (taken.get(match.start(), match.end()).isEmpty()) {
				taken.set(match.start(), match.end());
				if (match.skill() != null) {
					mentions.merge(match.skill(), 1, Integer::sum);
				}
			}
		}
		return mentions.entrySet()
			.stream()
			.filter(mentioned -> !mentioned.getKey().matchedBy(vocabularyMatched))
			.filter(mentioned -> !mentioned.getKey().inResume(resumeText))
			.sorted(MOST_MENTIONS_THEN_TERM)
			.map(mentioned -> mentioned.getKey().term())
			.toList();
	}

	/** The skill whose term is exactly {@code term}, as {@link #gaps} names it; empty when there is none (CAP-21). */
	static Optional<Skill> byTerm(String term) {
		return SKILLS.stream().filter(skill -> skill.term().equals(term)).findFirst();
	}

	private static Skill skill(String term, String... aliases) {
		return new Skill(term, List.of(aliases), false, List.of());
	}

	private static Skill cased(String term, String... aliases) {
		return new Skill(term, List.of(aliases), true, List.of());
	}

	/**
	 * A dictionary entry: the term shown, its aliases, whether its names match a description only in their exact
	 * spelling, and short forms that count only in a resume, in their exact spelling.
	 */
	static final class Skill {

		/** A version number right after a name in a resume: C++17, Python3, Java8, Vue3. */
		private static final String VERSION = "(?:\\d+(?:\\.\\d+)*)?";

		private final String term;

		private final boolean caseSensitive;

		/** Term first, then the aliases in order, each with its description pattern. */
		private final Map<String, Pattern> patterns = new LinkedHashMap<>();

		private final List<Pattern> resumePatterns = new ArrayList<>();

		private final List<Pattern> factPatterns = new ArrayList<>();

		private Skill(String term, List<String> aliases, boolean caseSensitive, List<String> resumeForms) {
			this.term = term;
			this.caseSensitive = caseSensitive;
			Stream.concat(Stream.of(term), aliases.stream()).forEach(name -> {
				this.patterns.put(name, AtsVocabulary.termPattern(name, caseSensitive));
				this.resumePatterns.add(versioned(name, false));
				this.factPatterns.add(versioned(name, caseSensitive));
			});
			resumeForms.forEach(form -> this.resumePatterns
				.add(Pattern.compile("(?<![A-Za-z0-9/-])" + Pattern.quote(form) + "(?![A-Za-z0-9/-])")));
		}

		/** {@code name} as a whole term, maybe with a version number right after it ("C++17", "Python3"). */
		private static Pattern versioned(String name, boolean caseSensitive) {
			return Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(name) + VERSION + "(?![A-Za-z0-9])",
					caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		}

		/**
		 * This skill, also found in a resume by these short forms: in their exact spelling, and touching no letter,
		 * digit, hyphen or slash (so "Go" is not found in "Go-live" or "Go/No-Go").
		 */
		private Skill resumeForms(String... forms) {
			List<String> aliases = List.copyOf(patterns.keySet()).subList(1, patterns.size());
			return new Skill(term, aliases, caseSensitive, List.of(forms));
		}

		String term() {
			return term;
		}

		boolean caseSensitive() {
			return caseSensitive;
		}

		/** The term and the aliases. */
		List<String> names() {
			return List.copyOf(patterns.keySet());
		}

		/** Whether a term or alias matches {@code description}, as a description is matched. */
		boolean namedIn(String description) {
			return patterns.values().stream().anyMatch(pattern -> pattern.matcher(description).find());
		}

		/** Whether a name (ignoring case, maybe versioned) or a resume-only short form matches {@code resumeText}. */
		boolean inResume(String resumeText) {
			return resumePatterns.stream().anyMatch(pattern -> pattern.matcher(resumeText).find());
		}

		/**
		 * The patterns a profile fact names this skill by (CAP-21): each term and alias as a description is matched
		 * (exact spelling when case-sensitive, else ignoring case), also with a version number right after it
		 * ("Python3"); never the resume-only short forms.
		 */
		List<Pattern> factPatterns() {
			return List.copyOf(factPatterns);
		}

		/** Whether a term or alias equals, ignoring case, one of {@code names} (lower-cased). */
		private boolean matchedBy(Set<String> names) {
			return patterns.keySet().stream().anyMatch(name -> names.contains(name.toLowerCase(Locale.ROOT)));
		}

		@Override
		public String toString() {
			return term;
		}

	}

	private record Name(Skill skill, String text, Pattern pattern) {
	}

	/** A span of the description a name matched; {@code skill} is {@code null} for a vocabulary name. */
	private record Match(int start, int end, String name, Skill skill) {
	}

}
