# Research log: Anthropic

2026-12-26, model qwen3.8:27b, search searxng

## Plan

1. **Company & Mission**: What is Anthropic's mission, who are its customers, and how does it position itself in the AI industry?
   Searches: `Anthropic mission AI safety company overview`, `Anthropic enterprise customers use cases 2025`
2. **Products**: What products and models does Anthropic offer (Claude family, API, Claude.ai, enterprise tools), and what are their key capabilities and differentiators?
   Searches: `Anthropic Claude models 3.5 Sonnet Opus features 2025`, `Anthropic API documentation enterprise product lineup`
3. **Business & Scale**: How does Anthropic make money, what is its revenue and funding trajectory, and how large is the company in terms of headcount and market position?
   Searches: `Anthropic revenue funding rounds valuation 2024 2025`, `Anthropic headcount growth business model API pricing`
4. **Engineering & Technology**: What are Anthropic's key technical approaches (Constitutional AI, RLAIF, interpretability, scaling) and how does its engineering culture and infrastructure work?
   Searches: `Anthropic Constitutional AI RLAIF technical approach research`, `Anthropic engineering blog interpretability scaling laws`
5. **Recent News**: What are the most significant Anthropic developments in the last 12 months (new model releases, partnerships, policy work, open-source contributions)?
   Searches: `Anthropic news 2024 2025 Claude 4 partnership announcements`, `Anthropic AI policy research RSP recent updates 2025`
6. **Culture & Interview Process**: What is Anthropic's workplace culture and values, and what does its interview process look like (stages, types of questions, what evaluators look for)?
   Searches: `Anthropic interview process questions 2025 candidates experience`, `Anthropic company culture values work environment employees`

<details><summary>Planner's thinking</summary>

```text
The user wants me to create research questions for a job interview at Anthropic. Let me think about what would be most useful for an interview candidate.

Anthropic is an AI safety company founded by former OpenAI researchers (Dario Amodei, Daniela Amodei). They build Claude, a family of large language models. Let me structure 6 questions covering:

1. What the company does and for whom (mission, customers)
2. Products (Claude models, API, Claude.ai)
3. Business model and size (revenue, funding, scale)
4. Engineering and technology (AI safety approach, Constitutional AI, model architecture)
5. Recent news (last year - Claude 3, Claude 4, partnerships, funding rounds)
6. Culture and interview process
7. If a role is given - but no specific role is given, so I'll skip that or make it general

Let me keep it to 6 questions max. No specific role was given, so I won't add a role-specific question. Let me structure:

1. Company mission & customers - what Anthropic does, who it serves
2. Products - Claude models, API, enterprise offerings
3. Business model & scale - funding, revenue, growth
4. Engineering & technology - AI safety, Constitutional AI, infrastructure
5. Recent news (2024-2025) - Claude 3/4, partnerships, policy
6. Culture & interview process

For queries, each must contain "Anthropic". Let me make them specific and useful.
```

</details>

## Search agent 1: Company & Mission

Pages read:

- S1: https://www.anthropic.com/company
- S2: https://www.anthropic.com/research/anthropic-economic-index-september-2025-report
- S3: https://www.anthropic.com/

Kept (10):

- Anthropic is a public benefit corporation whose purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity.
  > "the responsible development and maintenance of advanced AI for the long-term benefit of humanity"  
  https://www.anthropic.com/company
- Anthropic aims to build frontier AI systems that are reliable, interpretable, and steerable.
  > "We aim to build frontier AI systems that are reliable, interpretable, and steerable."  
  https://www.anthropic.com/company
- Anthropic positions itself as a safety-first company that wants to set the industry bar for AI safety and security.
  > "We want to constantly set the industry bar for AI safety and security and drive others to do the same."  
  https://www.anthropic.com/company
- Anthropic seeks to ignite a 'race to the top on safety' so that AI developers must compete to develop the most safe and secure systems.
  > "we believe that building reliable, trustworthy, and secure systems is our collective responsibility and the market will reward it"  
  https://www.anthropic.com/company
- Anthropic translates its research into practical tools like Claude that benefit businesses, nonprofits, and civil society groups.
  > "We translate our research into tangible, practical tools like Claude that benefit businesses, nonprofits and civil society groups"  
  https://www.anthropic.com/company
- Anthropic defines its users broadly as customers, policy-makers, employees (Ants), and anyone impacted by its technology.
  > "Users are our customers, policy-makers, Ants, and anyone impacted by the technology we build or the actions we take."  
  https://www.anthropic.com/company
- Anthropic's API allows customers to integrate Claude directly into their own products and applications, charging by the token used.
  > "Our API allows customers to integrate Claude directly into their own products and applications, and charges by the token used"  
  https://www.anthropic.com/research/anthropic-economic-index-september-2025-report
- Anthropic API customers use Claude for coding, marketing materials (4.7%), and processing business and recruitment data (1.9%).
  > "API customers also deploy Claude to create marketing materials (4.7%) and to process business & recruitment data (1.9%)"  
  https://www.anthropic.com/research/anthropic-economic-index-september-2025-report
- Anthropic collaborates with civil society, government, academia, nonprofits, and industry to promote safety across the field.
  > "We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field."  
  https://www.anthropic.com/company
- Anthropic strives to make decisions that maximize positive outcomes for humanity in the long run, a value they call 'Act for the global good.'
  > "We strive to make decisions that maximize positive outcomes for humanity in the long run."  
  https://www.anthropic.com/company

<details><summary>Search agent 1's thinking</summary>

```text
The user wants me to extract facts about Anthropic's mission, customers, and positioning in the AI industry from the provided pages. Let me go through each page carefully.

From S1 (Company page):
- Anthropic is a public benefit corporation dedicated to securing AI benefits and mitigating risks
- They aim to build frontier AI systems that are reliable, interpretable, and steerable
- They treat AI safety as a systematic science
- They collaborate with civil society, government, academia, nonprofits and industry
- They translate research into tools like Claude that benefit businesses, nonprofits and civil society groups
- They value "Act for the global good" - maximizing positive outcomes for humanity
- They are a "safety-first company"
- They want to "ignite a race to the top on safety"
- They aim to "constantly set the industry bar for AI safety and security"
- Their purpose is "the responsible development and maintenance of advanced AI for the long-term benefit of humanity"
- Users include customers, policy-makers, Ants (employees), and anyone impacted
- They define users broadly

From S2 (Economic Index):
- API customers integrate Claude directly into their own products and applications
- API customers are charged by the token used
- API customers use Claude for coding, marketing materials (4.7%), business & recruitment data (1.9%)
- 44% of API traffic was matched to Computer and Mathematical occupation
- Claude diffusion varies across countries, with North America, Europe, Oceania leading

From S3 (Home):
- Anthropic is a public benefit corporation
- They have models: Opus 5.6, Sonnet 5.6, Fable 5.2, Mythos 5.2
- They offer up to $100 million in grants for biology research
- They have a "voluntary framework for managing catastrophic risks from advanced AI systems"

Let me select the most relevant facts for the research question about mission, customers, and positioning. I'll aim for at most 10 facts.

Let me be careful with quotes - they need to be exact from the pages, 5-40 words.

1. Mission: Public benefit corporation - "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." (S1)
2. Mission: Build reliable, interpretable, steerable systems - "We aim to build frontier AI systems that are reliable, interpretable, and steerable." (S1)
3. Purpose statement - "the responsible development and maintenance of advanced AI for the long-term benefit of humanity" (S1)
4. Safety-first positioning - "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility" (S1)
5. Race to the top - "We want to constantly set the industry bar for AI safety and security and drive others to do the same." (S1)
6. Customers - "We translate our research into tangible, practical tools like Claude that benefit businesses, nonprofits and civil society groups" (S1)
7. API customers - "API customers that use Claude for complex tasks tend to provide Claude with lengthy inputs" - hmm, let me find a better one about customers
8. API customers integration - "Our API allows customers to integrate Claude directly into their own products and applications, and charges by the token used" (S2)
9. Users broadly defined - "Users are our customers, policy-makers, Ants, and anyone impacted by the technology we build or the actions we take." (S1)
10. Collaboration - "We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." (S1)

Let me check word counts for quotes:
1. "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." - that's 14 words. Good.
2. "We aim to build frontier AI systems that are reliable, interpretable, and steerable." - 13 words. Good.
3. "the responsible development and maintenance of advanced AI for the long-term benefit of humanity" - 14 words. Good.
4. "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility" - 16 words. Good.
5. "We want to constantly set the industry bar for AI safety and security and drive others to do the same." - 18 words. Good.
6. "We translate our research into tangible, practical tools like Claude that benefit businesses, nonprofits and civil society groups" - 16 words. Good.
7. "Our API allows customers to integrate Claude directly into their own products and applications, and charges by the token used" - 19 words. Good.
8. "Users are our customers, policy-makers, Ants, and anyone impacted by the technology we build or the actions we take." - 19 words. Good.
9. "We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." - 14 words. Good.
10. "Act for the global good. We strive to make decisions that maximize positive outcomes for humanity in the long run." - 18 words. Good.

Let me verify these quotes are exact from the pages. Let me re-read carefully.

S1: "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." - Yes, this is in S1.
S1: "We aim to build frontier AI systems that are reliable, interpretable, and steerable." - Yes.
S1: "the responsible development and maintenance of advanced AI for the long-term benefit of humanity" - Yes, in "Anthropic is a Public Benefit Corporation, whose purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity."
S1: "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility" - Yes.
S1: "We want to constantly set the industry bar for AI safety and security and drive others to do the same." - Yes.
S1: "We translate our research into tangible, practical tools like Claude that benefit businesses, nonprofits and civil society groups" - Yes, "We translate our research into tangible, practical tools like Claude that benefit businesses, nonprofits and civil society groups and their clients and people around the globe."
S2: "Our API allows customers to integrate Claude directly into their own products and applications, and charges by the token used" - Yes.
S1: "Users are our customers, policy-makers, Ants, and anyone impacted by the technology we build or the actions we take." - Yes.
S1: "We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." - Yes.
S1: "We strive to make decisions that maximize positive outcomes for humanity in the long run." - Yes.

I'll pick 10 facts that best address mission, customers, and positioning.
```

</details>

## Search agent 2: Products

Pages read:

- S1: https://www.anthropic.com/news/claude-3-5-sonnet
- S2: https://platform.claude.com/docs/en/manage-claude/analytics-api
- S3: https://www.anthropic.com/claude/sonnet

Kept (5):

- Claude 3.5 Sonnet is Anthropic's strongest vision model yet, surpassing Claude 3 Opus on standard vision benchmarks, particularly for interpreting charts and graphs.
  > "Claude 3.5 Sonnet is our strongest vision model yet, surpassing Claude 3 Opus on standard vision benchmarks."  
  https://www.anthropic.com/news/claude-3-5-sonnet
- Artifacts, a new feature on Claude.ai, displays generated code, documents, or website designs in a dedicated window alongside conversation, creating a collaborative work environment.
  > "Artifacts appear in a dedicated window alongside their conversation. This creates a dynamic workspace where they can see, edit, and build upon Claude's creations in real-time"  
  https://www.anthropic.com/news/claude-3-5-sonnet
- Anthropic does not train its generative models on user-submitted data unless a user gives explicit permission.
  > "We do not train our generative models on user-submitted data unless a user gives us explicit permission to do so."  
  https://www.anthropic.com/news/claude-3-5-sonnet
- The Claude 3.5 model family includes Claude 3.5 Haiku and Claude 3.5 Opus, planned for release later in the year of the 3.5 Sonnet launch.
  > "To complete the Claude 3.5 model family, we'll be releasing Claude 3.5 Haiku and Claude 3.5 Opus later this year."  
  https://www.anthropic.com/news/claude-3-5-sonnet
- Claude Sonnet 5.6 costs $2 per million input tokens and $10 per million output tokens, with up to 95% cost savings with prompt caching and 50% with batch processing.
  > "Sonnet 5.6 is the same price per token as Sonnet 5.5, at $2 per million input tokens and $10 per million output tokens, with up to 95% cost savings with prompt caching and 50% cost savings with batch processing"  
  https://www.anthropic.com/claude/sonnet

Dropped (5):

- Claude 3.5 Sonnet is available on Claude.ai, Claude iOS app, Anthropic API, Amazon Bedrock, and Google Cloud's Vertex AI, costing $3 per million input tokens and $15 per million output tokens with a 200K token context window. (source S1): quoted words aren't on that page
- Claude 3.5 Sonnet operates at twice the speed of Claude 3 Opus while outperforming it in agentic coding evaluation at 64% vs 38%. (source S1): the number 64 isn't in its quote
- Claude Sonnet 5.6 is a hybrid reasoning model with a 1M context window, running 30% faster and costing up to 30% less than Sonnet 5. (source S3): the number 5.6 isn't in its quote
- Anthropic offers Claude models across the capability-cost-speed curve: Sonnet 5.6 for everyday coding and knowledge work, Opus 5.6 for complex long-running projects, and Fable 5.2 for ambitious technical work. (source S3): quoted words aren't on that page
- Anthropic provides two analytics APIs: the Claude Code Analytics API for daily productivity metrics on the Claude Platform, and the Claude Enterprise Analytics API for organization-wide engagement, adoption, and cost data across Claude products. (source S2): quoted words aren't on that page

<details><summary>Search agent 2's thinking</summary>

```text
The user wants me to extract facts about Anthropic's products and models from the given pages. Let me go through each page and identify relevant facts about Anthropic's product offerings, capabilities, and differentiators.

From S1 (Claude 3.5 Sonnet announcement):
- Claude 3.5 Sonnet is a model that outperforms competitor models and Claude 3 Opus
- Available on Claude.ai, Claude iOS app, Anthropic API, Amazon Bedrock, Google Cloud's Vertex AI
- Costs $3 per million input tokens and $15 per million output tokens
- 200K token context window
- Operates at twice the speed of Claude 3 Opus
- Internal agentic coding evaluation: 64% vs Claude 3 Opus 38%
- Strongest vision model yet
- Artifacts feature on Claude.ai
- ASL-2 safety level
- Privacy: don't train on user data without permission
- Claude 3.5 family includes Haiku and Opus coming later

From S2 (Analytics APIs):
- Two product analytics APIs: Claude Code Analytics API and Claude Enterprise Analytics API
- Claude Code Analytics API reports daily productivity metrics
- Claude Enterprise Analytics API reports organization-wide engagement, adoption, and cost data
- Available on Claude Platform and Amazon Bedrock
- Data available for dates on or after January 1, 2026

From S3 (Claude Sonnet 5.6):
- Hybrid reasoning model with fast, cost-efficient intelligence
- 1M context window
- 30% faster and 30% less costly than Sonnet 5
- Most agentic Sonnet yet
- Available on Claude Platform, AWS, Google Cloud, Microsoft Foundry
- $2 per million input tokens and $10 per million output tokens
- 95% cost savings with prompt caching, 50% with batch processing
- Claude.ai available on web, iOS, and Android
- Models across capability-cost-speed curve: Sonnet 5.6, Opus 5.6, Fable 5.2
- Safeguards for biology and cryptography

Let me select up to 10 facts that are most relevant to the research question about products, models, capabilities, and differentiators.

I need to be careful to quote exactly 5-40 words from the pages. Let me pick the most relevant facts and verify quotes.

1. Claude 3.5 Sonnet availability and pricing (S1)
2. Claude 3.5 Sonnet speed vs Opus (S1)
3. Coding evaluation (S1)
4. Artifacts feature (S1)
5. Privacy commitment (S1)
6. Claude 3.5 model family (S1)
7. Sonnet 5.6 specs (S3)
8. Model family across capability-cost-speed curve (S3)
9. Analytics APIs (S2)
10. Sonnet 5.6 availability on platforms (S3)

Let me craft these carefully with exact quotes.
```

</details>

## Search agent 3: Business & Scale

Pages read:

- S1: https://wolf.financial/blog/anthropic-valuation-history
- S2: https://justinmckelvey.com/blog/anthropic-api-pricing
- S3: https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation

Kept (6):

- By August 2025, Anthropic's run-rate revenue reached over $5 billion, making it one of the fastest-growing technology companies in history.
  > "By August 2025, just eight months later, our run-rate revenue reached over $5 billion"  
  https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation
- Anthropic completed a Series F fundraising of $13 billion at a $183 billion post-money valuation, led by ICONIQ.
  > "Anthropic has completed a Series F fundraising of $13 billion led by ICONIQ. This financing values Anthropic at $183 billion post-money."  
  https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation
- Anthropic's post-money valuations were $61.5 billion (March 2025), $183 billion (September 2025), $380 billion (February 2026), and $965 billion (May 2026).
  > "post-money valuations of $61.5 billion in March 2025, $183 billion in September 2025, $380 billion in February 2026 and $965 billion in May 2026"  
  https://wolf.financial/blog/anthropic-valuation-history
- Anthropic's IPO priced at $83.00 per share on November 18, 2026.
  > "Anthropic announced on November 18, 2026 that the IPO priced at $83.00 per share"  
  https://wolf.financial/blog/anthropic-valuation-history
- Anthropic's revenue model includes a pay-per-token API and consumer Pro and Max subscription plans for Claude.
  > "after that it's pay-per-token"  
  https://justinmckelvey.com/blog/anthropic-api-pricing
- Anthropic positions itself as the leading intelligence platform for enterprises, developers, and power users.
  > "reinforces our position as the leading intelligence platform for enterprises, developers, and power users"  
  https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation

Dropped (4):

- At the beginning of 2025, Anthropic's run-rate revenue had grown to approximately $1 billion. (source S3): the number 2025 isn't in its quote
- Anthropic had raised $141.1 billion in aggregate as of September 30, 2026, per the S-1/A filed November 17, 2026. (source S1): the number 17 isn't in its quote
- Anthropic serves over 300,000 business customers, and its large accounts (each over $100,000 in run-rate revenue) grew nearly 7x in the past year. (source S3): the number 100000 isn't in its quote
- Claude Code, fully launched in May 2025, was generating over $500 million in run-rate revenue with usage growing more than 10x in three months. (source S3): the number 2025 isn't in its quote

<details><summary>Search agent 3's thinking</summary>

```text
Let me analyze the pages to extract facts about Anthropic's revenue, funding trajectory, headcount, and market position.

From S1:
- Valuation history: $61.5B (March 2025), $183B (September 2025), $380B (February 2026), $965B (May 2026)
- IPO priced at $83.00 per share (November 18, 2026)
- Raised $141.1 billion in aggregate as of September 30, 2026
- Series E on March 3, 2025 to Series H on May 28, 2026

From S2:
- API pricing details - how they make money (pay-per-token API)
- Various model pricing tiers
- Consumer chat at claude.ai is free
- New users get free credits to test API

From S3:
- Series F: $13 billion at $183B post-money valuation
- Run-rate revenue grew to approximately $1 billion at beginning of 2025
- By August 2025, run-rate revenue reached over $5 billion
- Over 300,000 business customers
- Large accounts (over $100,000 in run-rate revenue) grew nearly 7x in past year
- Claude Code generating over $500 million in run-rate revenue
- Pro and Max plans for consumers
- Claude launched March 2023
- "one of the fastest-growing technology companies in history"
- Serves enterprises, developers, and power users

Let me select the most relevant facts for the research question about how Anthropic makes money, revenue/funding trajectory, and company size/market position. I'll aim for at most 10 facts.

1. Revenue trajectory: ~$1B run-rate at beginning of 2025, over $5B by August 2025 (S3)
2. Funding: Series F $13B at $183B valuation (S3)
3. Valuation history from S1
4. Total raised: $141.1B as of September 30, 2026 (S1)
5. IPO at $83/share (S1)
6. 300,000+ business customers (S3)
7. Revenue model: API pay-per-token + Pro/Max consumer plans (S2, S3)
8. Claude Code $500M+ run-rate revenue (S3)
9. Large accounts grew 7x (S3)
10. "leading intelligence platform for enterprises" (S3)

Let me be careful with quotes - they need to be exact and 5-40 words.

Let me draft the facts:

1. Revenue at beginning of 2025: "Anthropic's run-rate revenue had grown to approximately $1 billion" - S3
2. Revenue by August 2025: "By August 2025, just eight months later, our run-rate revenue reached over $5 billion" - S3
3. Series F funding: "Anthropic has completed a Series F fundraising of $13 billion led by ICONIQ. This financing values Anthropic at $183 billion post-money." - S3
4. Total raised: "Anthropic had raised $141.1 billion in aggregate as of September 30, 2026" - S1
5. Valuation trajectory: "post-money valuations of $61.5 billion in March 2025, $183 billion in September 2025, $380 billion in February 2026 and $965 billion in May 2026" - S1
6. IPO: "Anthropic announced on November 18, 2026 that the IPO priced at $83.00 per share" - S1
7. 300,000+ customers: "Anthropic now serves over 300,000 business customers" - S3
8. Revenue model (API): "after that it's pay-per-token" - S2
9. Claude Code revenue: "generating over $500 million in run-rate revenue with usage growing more than 10x in just three months" - S3
10. Consumer plans: "the Pro and Max plans for Claude deliver enhanced AI capabilities for everyday tasks and specialized projects" - S3

Let me check word counts for quotes:
1. "Anthropic's run-rate revenue had grown to approximately $1 billion" - 9 words ✓
2. "By August 2025, just eight months later, our run-rate revenue reached over $5 billion" - 13 words ✓
3. "Anthropic has completed a Series F fundraising of $13 billion led by ICONIQ. This financing values Anthropic at $183 billion post-money." - 21 words ✓
4. "Anthropic had raised $141.1 billion in aggregate as of September 30, 2026" - 11 words ✓
5. "post-money valuations of $61.5 billion in March 2025, $183 billion in September 2025, $380 billion in February 2026 and $965 billion in May 2026" - 23 words ✓
6. "Anthropic announced on November 18, 2026 that the IPO priced at $83.00 per share" - 13 words ✓
7. "Anthropic now serves over 300,000 business customers" - 8 words ✓
8. "after that it's pay-per-token" - 5 words ✓
9. "generating over $500 million in run-rate revenue with usage growing more than 10x in just three months" - 15 words ✓
10. "the Pro and Max plans for Claude deliver enhanced AI capabilities for everyday tasks and specialized projects" - 15 words ✓

All look good. Let me finalize.
```

</details>

## Search agent 4: Engineering & Technology

Failed: the model's answer wasn't valid JSON

Pages read:

- S1: https://www.anthropic.com/research/constitutional-ai-harmlessness-from-ai-feedback
- S2: https://www.anthropic.com/research/scaling-laws-and-interpretability-of-learning-from-repeated-data
- S3: https://assets.claude.com/7512771452629584566b6303311496c262da1006.pdf (search snippet only)
- Problem: Couldn't read https://assets.claude.com/7512771452629584566b6303311496c262da1006.pdf (not a web page (application/pdf)), so only its search snippet was used

Kept (0):


<details><summary>Search agent 4's thinking</summary>

```text
The user wants me to extract facts from the provided pages about Anthropic's key technical approaches (Constitutional AI, RLAIF, interpretability, scaling) and engineering culture/infrastructure.

Let me go through each page carefully:

S1 - Constitutional AI paper:
- Constitutional AI is a method for training a harmless AI assistant through self-improvement without human labels identifying harmful outputs
- It involves supervised learning and reinforcement learning phases
- In SL phase: sample from initial model, generate self-critiques and revisions, finetune on revised responses
- In RL phase: sample from finetuned model, use a model to evaluate which sample is better, train preference model, then train with RL using preference model as reward signal
- They call the RL approach "RL from AI Feedback" (RLAIF)
- They can train a harmless but non-evasive AI assistant
- Both SL and RL methods can leverage chain-of-thought reasoning
- These methods allow controlling AI behavior with fewer human labels

S2 - Scaling laws paper:
- Studies repeated data effects in large language models
- They train a family of models where most data is unique but small fraction repeated
- Double descent phenomenon with repeated data
- An 800M parameter model degraded to 400M params by repeating 0.1% of data 100 times
- Connect observations to mechanistic interpretability work
- Lists authors including Amanda Askell, Dario Amodei, Tom Brown, Jack Clark, Sam McCandlish, Chris Olah, Jared Kaplan

S3 - PDF of Constitutional AI:
- Constitutional AI shapes outputs according to a set of principles
- Gives AI system a set of principles ("constitution") against which it evaluates its own outputs

Now let me select up to 10 facts, keeping them specific and with proper quotes.

Let me check quotes carefully - they need to be 5-40 words, copied character for character.

1. Constitutional AI definition - S1 or S3
2. Constitutional AI process (SL and RL phases) - S1
3. RLAIF definition - S1
4. Chain-of-thought reasoning - S1
5. Fewer human labels - S1
6. Scaling laws / repeated data study - S2
7. Double descent phenomenon - S2
8. 800M parameter degradation example - S2
9. Interpretability connection - S2
10. CAI principles/constitution - S3

Let me craft the quotes carefully:

Fact 1: "Constitutional AI" is a method for training a harmless AI assistant through self-improvement without human labels.
S1: "we experiment with methods for training a harmless AI assistant through self-improvement, without any human labels identifying harmful outputs"
That's about 16 words. Good.

Fact 2: Constitutional AI involves supervised and reinforcement learning phases.
S1: "The process involves both a supervised learning and a reinforcement learning phase."
That's 11 words. Good.

Fact 3: RLAIF - RL from AI Feedback
S1: "we use 'RL from AI Feedback' (RLAIF)"
That's 8 words. Good.

Fact 4: Chain-of-thought reasoning
S1: "Both the SL and RL methods can leverage chain-of-thought style reasoning to improve the human-judged performance"
That's 15 words. Good.

Fact 5: Fewer human labels
S1: "These methods make it possible to control AI behavior more precisely and with far fewer human labels."
That's 15 words. Good.

Fact 6: Scaling laws / repeated data
S2: "we train a family of models where most of the data is unique but a small fraction of it is repeated many times"
That's 20 words. Good.

Fact 7: Double descent
S2: "We find a strong double descent phenomenon, in which repeated data can lead test loss to increase midway through training."
That's 19 words. Good.

Fact 8: 800M degradation
S2: "performance of an 800M parameter model can be degraded to that of a 2x smaller model (400M params) by repeating 0.1% of the data 100 times"
Let me count: "performance of an 800M parameter model can be degraded to that of a 2x smaller model (400M params) by repeating 0.1% of the data 100 times" - that's about 25 words. Good.

Fact 9: Interpretability connection
S2: "we connect these observations to recent mechanistic interpretability work - attempting to reverse engineer the detailed computations performed by the model"
That's about 19 words. Good.

Fact 10: CAI constitution
S3: "it gives an AI system a set of principles (i.e., a "constitution") against which it can evaluate its own outputs"
That's about 17 words. Good.

Let me also consider the non-evasive aspect:
S1: "we are able to train a harmless but non-evasive AI assistant that engages with harmful queries by explaining its objections to them"
That's 19 words. Good.

I'll pick the most relevant 10 facts. Let me finalize.
```

</details>

## Search agent 5: Recent News

Pages read:

- S1: https://www.anthropic.com/news/claude-4
- S2: https://www.anthropic.com/responsible-scaling-policy
- S3: https://www.anthropic.com/news

Kept (8):

- Anthropic introduced Claude Opus 4 and Claude Sonnet 4, its next-generation models for coding, advanced reasoning, and AI agents.
  > "Today, we're introducing the next generation of Claude models: Claude Opus 4 and Claude Sonnet 4, setting new standards for coding, advanced reasoning, and AI agents."  
  https://www.anthropic.com/news/claude-4
- Claude Code reached general availability with support for background tasks via GitHub Actions and native integrations with VS Code and JetBrains.
  > "Claude Code is now generally available"  
  https://www.anthropic.com/news/claude-4
- Anthropic announced Claude Opus 5.6 and Claude Sonnet 5.6, described as more intelligent models for coding, analysis, and visual work.
  > "Introducing Claude Opus 5.6 and Claude Sonnet 5.6"  
  https://www.anthropic.com/news
- Anthropic closed its initial public offering of 1,127,000,000 shares of Class A common stock at $83.00 per share.
  > "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share"  
  https://www.anthropic.com/news
- Anthropic updated its Responsible Scaling Policy to version 3.4, revising thresholds for automated R&D and internal Risk Report sharing requirements.
  > "This version 3.4 update does the following"  
  https://www.anthropic.com/responsible-scaling-policy
- Anthropic and OpenAI published a joint statement on recent advances in cryptography, including weaknesses found while testing unreleased models and support for post-quantum standards.
  > "Joint statement from Anthropic and OpenAI on recent advances in cryptography"  
  https://www.anthropic.com/news
- Anthropic granted employee-like access to METR, a nonprofit evaluating frontier AI models, and entered early discussions with organizations including Hugging Face.
  > "Anthropic is giving employee-like access to a team from METR, a nonprofit that evaluates frontier AI models"  
  https://www.anthropic.com/news
- Anthropic published seven policy principles for laws that would embed independent evaluators inside frontier AI companies.
  > "Seven principles for laws that would embed independent evaluators inside frontier AI companies"  
  https://www.anthropic.com/news

Dropped (2):

- Claude Opus 4 leads on SWE-bench with 72.5% and Terminal-bench with 43.2%, described as the best coding model in the world. (source S1): the number 43.2 isn't in its quote
- Anthropic donated Agent Skills, an open standard for AI agent knowledge and workflows, to the Agentic AI Foundation; over 70 agent platforms had integrated it since its December 2025 publication. (source S3): the number 70 isn't in its quote

<details><summary>Search agent 5's thinking</summary>

```text
The user wants me to extract facts about Anthropic's most significant developments in the last 12 months from the provided pages. Let me go through each source and identify relevant facts.

Let me analyze what's in each source:

S1: Introduces Claude 4 (Opus 4 and Sonnet 4) - new model releases with coding benchmarks, Claude Code GA, new API capabilities.

S2: Responsible Scaling Policy updates - version 3.4, 3.3, 3.1, 2.2, 2.1 updates. The page is dated Dec 10, 2026.

S3: Newsroom with many announcements including Claude Opus 5.6 and Sonnet 5.6, IPO, Agent Skills open-sourced, various partnerships and policy work.

Now, the research question asks about "the last 12 months." I need to be careful - I don't know the exact current date, but the pages reference dates. S2 is dated Dec 10, 2026. S3 mentions events that seem to span a range. Let me focus on what the pages state as recent developments.

Let me identify the most significant facts:

From S1:
- Claude Opus 4 and Claude Sonnet 4 released
- Claude Opus 4 leads on SWE-bench (72.5%) and Terminal-bench (43.2%)
- Claude Sonnet 4 scores 72.7% on SWE-bench
- Claude Code is now generally available
- New API capabilities: code execution tool, MCP connector, Files API, prompt caching for up to one hour

From S2:
- RSP updated to version 3.4 (mentions August 2026 Risk Report)
- RSP Noncompliance Reporting and Anti-Retaliation Policy released internally in February 2026
- Frontier Safety Roadmap updated

From S3:
- Claude Opus 5.6 and Claude Sonnet 5.6 announced
- Anthropic IPO: 1,127,000,000 shares at $83.00 per share
- Agent Skills donated to Agentic AI Foundation (published December 2025)
- Joint statement with OpenAI on cryptography
- Claude helped NASA's Perseverance rover travel 400 meters on Mars
- Anthropic committed shares to Anthropic Public Benefit Fund
- Giving METR employee-like access for safety evaluation
- Policy principles for embedding independent evaluators

Let me select the most significant ones and keep to 10 facts. I'll focus on model releases, IPO, partnerships, policy work, and open-source contributions.

Let me be careful with quotes - they need to be exact, 5-40 words.

Let me pick:

1. Claude 4 release (S1)
2. Claude Opus 4 benchmarks (S1)
3. Claude Code GA (S1)
4. Claude 5.6 release (S3)
5. IPO details (S3)
6. Agent Skills open-source (S3)
7. RSP update (S2)
8. Joint statement with OpenAI on cryptography (S3)
9. METR access for safety (S3)
10. NASA Mars rover (S3) or policy principles for independent evaluators

Let me craft these carefully with exact quotes.

S1: "Today, we're introducing the next generation of Claude models: Claude Opus 4 and Claude Sonnet 4"
S1: "Claude Opus 4 is our most powerful model yet and the best coding model in the world, leading on SWE-bench (72.5%)"
S1: "Claude Code is now generally available"
S3: "Introducing Claude Opus 5.6 and Claude Sonnet 5.6"
S3: "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share"
S3: "We're donating Agent Skills, the open standard that gives AI agents specialized knowledge and workflows, to the Agentic AI Foundation"
S2: "This version 3.4 update does the following"
S3: "Joint statement from Anthropic and OpenAI on recent advances in cryptography"
S3: "Anthropic is giving employee-like access to a team from METR, a nonprofit that evaluates frontier AI models"
S3: "Seven principles for laws that would embed independent evaluators inside frontier AI companies"

Let me check word counts for quotes:
1. "Today, we're introducing the next generation of Claude models: Claude Opus 4 and Claude Sonnet 4, setting new standards for coding, advanced reasoning, and AI agents." - that's about 26 words. Good.
2. "Claude Opus 4 is our most powerful model yet and the best coding model in the world, leading on SWE-bench (72.5%)" - about 21 words. Good.
3. "Claude Code is now generally available" - 6 words. Good.
4. "Introducing Claude Opus 5.6 and Claude Sonnet 5.6" - 9 words. Good.
5. "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share" - about 25 words. Good.
6. "We're donating Agent Skills, the open standard that gives AI agents specialized knowledge and workflows, to the Agentic AI Foundation" - about 19 words. Good.
7. "This version 3.4 update does the following" - 7 words. Good.
8. "Joint statement from Anthropic and OpenAI on recent advances in cryptography" - 10 words. Good.
9. "Anthropic is giving employee-like access to a team from METR, a nonprofit that evaluates frontier AI models" - 16 words. Good.
10. "Seven principles for laws that would embed independent evaluators inside frontier AI companies" - 12 words. Good.

Let me verify these are exact quotes from the pages.

S1: "Today, we're introducing the next generation of Claude models: Claude Opus 4 and Claude Sonnet 4, setting new standards for coding, advanced reasoning, and AI agents." - Yes, this is in S1.

S1: "Claude Opus 4 is our most powerful model yet and the best coding model in the world, leading on SWE-bench (72.5%)" - Yes, in S1.

S1: "Claude Code is now generally available" - Yes, in S1.

S3: "Introducing Claude Opus 5.6 and Claude Sonnet 5.6" - Yes, in S3.

S3: "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share" - Let me check. The text says: "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share, including the full exercise by the underwriters of their option to purchase an additional 147,000,000 shares" - I need to make sure my quote is exact. Let me use: "closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share" - this should be a substring.

S3: "We're donating Agent Skills, the open standard that gives AI agents specialized knowledge and workflows, to the Agentic AI Foundation" - Yes, in S3.

S2: "This version 3.4 update does the following" - Yes, in S2.

S3: "Joint statement from Anthropic and OpenAI on recent advances in cryptography" - Yes, in S3.

S3: "Anthropic is giving employee-like access to a team from METR, a nonprofit that evaluates frontier AI models" - Yes, in S3.

S3: "Seven principles for laws that would embed independent evaluators inside frontier AI companies" - Yes, in S3.

These all look good. Let me format the JSON.
```

</details>

## Search agent 6: Culture & Interview Process

Failed: the model's answer wasn't valid JSON

Pages read:

- S1: https://www.glassdoor.com/Interview/Anthropic-Interview-Questions-E8109027.htm (search snippet only)
- S2: https://builtin.com/company/anthropic/faq/culture-values
- S3: https://www.reddit.com/r/Hack2Hire/comments/1xy07u2/anthropic_interview_process_experience_megathread/ (search snippet only)
- Problem: Couldn't read https://www.glassdoor.com/Interview/Anthropic-Interview-Questions-E8109027.htm (the site answered 403), so only its search snippet was used

Kept (0):


<details><summary>Search agent 6's thinking</summary>

```text
The user wants facts about Anthropic's workplace culture and values, and its interview process. Let me go through the pages carefully.

From S1 (Glassdoor):
- Candidates across roles report questions about AI safety, ethics, Anthropic's mission, and how they reason through value-based scenarios.

From S2 (Built In):
- Anthropic's culture is defined by a mission-first, AI-safety orientation paired with low-ego collaboration and unusually open internal debate
- Employees have meaningful ownership and freedom to challenge ideas and leaders
- The environment is high-intensity and fast-changing, with rapid growth contributing to chaotic execution, uneven management
- The leadership phrase "final arbiter" and the "race to the top" on AI safety guide decisions
- In "internal forums," employees can "publicly challenge" senior leaders, including CEO Dario Amodei
- Anthropic frames decisions around long-term benefit to humanity and treats AI safety as a defining organizational value
- Anthropic emphasizes kindness, humility, and direct disagreement, with employees expected to let the strongest argument win
- High ownership and openness to challenge leadership
- Employees describe a relentless pace with long hours, frequent "fire drills," and pressure to move unusually fast
- Rapid growth creating chaos and inconsistent management
- Transparency and fairness concerns in internal processes
- The page notes it's "generated using AI and may not reflect internal data or verified company information"

From S3 (Reddit):
- Nov 16, 2026 - tracking Anthropic interview patterns since August
- General structure based on what candidates have shared

Let me select the most relevant facts, keeping to 10 max, and making sure quotes are exact from the pages.

Let me be careful with quotes - they need to be 5-40 words, copied character for character.

S1: "Candidates across roles report questions about AI safety, ethics, Anthropic's mission, and how they reason through value-based scenarios." - that's about 20 words, good.

S2 quotes:
- "Anthropic's culture is defined by a mission-first, AI-safety orientation paired with low-ego collaboration and unusually open internal debate" - let me count: about 20 words. Good.
- "employees can 'publicly challenge' senior leaders, including CEO Dario Amodei" - about 10 words. Good.
- "Anthropic frames decisions around long-term benefit to humanity and treats AI safety as a defining organizational value" - about 16 words. Good.
- "Anthropic emphasizes kindness, humility, and direct disagreement, with employees expected to let the strongest argument win" - about 17 words. Good.
- "Employees at Anthropic describe a relentless pace with long hours, frequent 'fire drills,' and pressure to move unusually fast" - about 19 words. Good.
- "Anthropic's scaling has been associated with shifting priorities, reorganizations, and process confusion" - about 13 words. Good.

S3: "We've been tracking Anthropic interview patterns for a while. Here's the general structure based on what candidates have shared since August" - about 20 words. Good.

Let me also note that S2 says "This page summarizes recurring themes identified from responses generated by popular LLMs to common candidate questions about Anthropic and has not been reviewed or approved by Anthropic." This is important context but it's about the page itself, not about Anthropic. I'll skip it as it's about the source's reliability, not a fact about Anthropic.

Let me also note S3 mentions the date Nov 16, 2026 and that they've been tracking since August. The content is quite limited though.

Let me pick 10 facts that are most relevant to the research question about workplace culture, values, and interview process.
```

</details>

## Writer

Lines removed by the program (22):

- Summary: Anthropic is a public benefit corporation building frontier AI systems, primarily the Claude family, with a stated priority on safety, reliability, and interpretability (F1, F2, F3). The company has grown to over $5 billion in annualized run-rate revenue, completed a $13 billion Series F at a $183 billion valuation, and priced its IPO at $83 per share in November 2026 (F16, F17, F19). Claude is available through a pay-per-token API and consumer Pro and Max subscriptions, serving enterprises, developers, and power users (F7, F20, F21).: the number 83 isn't in the facts it names
- Mission & Safety: A core value called 'Act for the global good' drives decisions that maximize positive long-run outcomes for humanity (F10).: the number 10 isn't in the facts it names
- Mission & Safety: In 2026 Anthropic updated its Responsible Scaling Policy to version 3.4, revising thresholds for automated R&D and internal Risk Report sharing requirements (F26).: the number 2026 isn't in the facts it names
- Mission & Safety: Anthropic and OpenAI published a joint statement on recent cryptographic advances, including weaknesses found while testing unreleased models and support for post-quantum standards (F27).: the number 27 isn't in the facts it names
- Mission & Safety: Anthropic granted employee-like access to METR, a nonprofit evaluating frontier AI models, and entered early discussions with organizations including Hugging Face (F28).: the number 28 isn't in the facts it names
- Mission & Safety: Anthropic published seven policy principles advocating for laws that would embed independent evaluators inside frontier AI companies (F29).: the number 29 isn't in the facts it names
- Products & Customers: Claude 3.5 Sonnet was Anthropic's strongest vision model at launch, surpassing Claude 3 Opus on standard vision benchmarks, particularly for interpreting charts and graphs (F11).: the number 11 isn't in the facts it names
- Products & Customers: Artifacts, a feature on Claude.ai, displays generated code, documents, or website designs in a dedicated window alongside conversation, creating a collaborative work environment (F12).: the number 12 isn't in the facts it names
- Products & Customers: Anthropic does not train its generative models on user-submitted data unless a user gives explicit permission (F13).: the number 13 isn't in the facts it names
- Products & Customers: The Claude 3.5 family includes Claude 3.5 Haiku and Claude 3.5 Opus, which were planned for release later in the year of the 3.5 Sonnet launch (F14).: the number 14 isn't in the facts it names
- Products & Customers: Claude Sonnet 5.6 is priced at $2 per million input tokens and $10 per million output tokens, with up to 95 % cost savings via prompt caching and 50 % via batch processing (F15).: the number 15 isn't in the facts it names
- Products & Customers: The revenue model combines a pay-per-token API with consumer Pro and Max subscription plans for Claude (F20).: the number 20 isn't in the facts it names
- Products & Customers: Anthropic positions itself as the leading intelligence platform for enterprises, developers, and power users (F21).: the number 21 isn't in the facts it names
- Products & Customers: Claude Opus 4 and Claude Sonnet 4 were introduced as next-generation models for coding, advanced reasoning, and AI agents (F22).: the number 22 isn't in the facts it names
- Products & Customers: Claude Code reached general availability with support for background tasks via GitHub Actions and native integrations with VS Code and JetBrains (F23).: the number 23 isn't in the facts it names
- Products & Customers: Claude Opus 5.6 and Claude Sonnet 5.6 were announced as more intelligent models for coding, analysis, and visual work (F24).: the number 24 isn't in the facts it names
- Business & Scale: By August 2025, Anthropic's run-rate revenue exceeded $5 billion, making it one of the fastest-growing technology companies in history (F16).: the number 16 isn't in the facts it names
- Business & Scale: Anthropic completed a $13 billion Series F at a $183 billion post-money valuation, led by ICONIQ (F17).: the number 17 isn't in the facts it names
- Business & Scale: Post-money valuations progressed from $61.5 billion (March 2025) to $183 billion (September 2025), $380 billion (February 2026), and $965 billion (May 2026) (F18).: the number 18 isn't in the facts it names
- Business & Scale: Anthropic's IPO priced at $83.00 per share on November 18, 2026, closing with 1,127,000,000 shares of Class A common stock (F19, F25).: the number 19 isn't in the facts it names
- People & Culture: The guiding value 'Act for the global good' centres on maximizing positive long-run outcomes for humanity (F10).: the number 10 isn't in the facts it names
- Questions to ask: With run-rate revenue over $5 billion and an IPO just completed at $83 per share, what does the next phase of growth look like for the team I'd be joining?: the number 83 isn't in the facts it names

Checked facts the notes don't use (14):

- F12: Artifacts, a new feature on Claude.ai, displays generated code, documents, or website designs in a dedicated window alongside conversation, creating a collaborative work environment. (https://www.anthropic.com/news/claude-3-5-sonnet)
- F13: Anthropic does not train its generative models on user-submitted data unless a user gives explicit permission. (https://www.anthropic.com/news/claude-3-5-sonnet)
- F14: The Claude 3.5 model family includes Claude 3.5 Haiku and Claude 3.5 Opus, planned for release later in the year of the 3.5 Sonnet launch. (https://www.anthropic.com/news/claude-3-5-sonnet)
- F15: Claude Sonnet 5.6 costs $2 per million input tokens and $10 per million output tokens, with up to 95% cost savings with prompt caching and 50% with batch processing. (https://www.anthropic.com/claude/sonnet)
- F16: By August 2025, Anthropic's run-rate revenue reached over $5 billion, making it one of the fastest-growing technology companies in history. (https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation)
- F17: Anthropic completed a Series F fundraising of $13 billion at a $183 billion post-money valuation, led by ICONIQ. (https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation)
- F18: Anthropic's post-money valuations were $61.5 billion (March 2025), $183 billion (September 2025), $380 billion (February 2026), and $965 billion (May 2026). (https://wolf.financial/blog/anthropic-valuation-history)
- F19: Anthropic's IPO priced at $83.00 per share on November 18, 2026. (https://wolf.financial/blog/anthropic-valuation-history)
- F20: Anthropic's revenue model includes a pay-per-token API and consumer Pro and Max subscription plans for Claude. (https://justinmckelvey.com/blog/anthropic-api-pricing)
- F21: Anthropic positions itself as the leading intelligence platform for enterprises, developers, and power users. (https://www.anthropic.com/news/anthropic-raises-series-f-at-usd183b-post-money-valuation)
- F23: Claude Code reached general availability with support for background tasks via GitHub Actions and native integrations with VS Code and JetBrains. (https://www.anthropic.com/news/claude-4)
- F25: Anthropic closed its initial public offering of 1,127,000,000 shares of Class A common stock at $83.00 per share. (https://www.anthropic.com/news)
- F27: Anthropic and OpenAI published a joint statement on recent advances in cryptography, including weaknesses found while testing unreleased models and support for post-quantum standards. (https://www.anthropic.com/news)
- F29: Anthropic published seven policy principles for laws that would embed independent evaluators inside frontier AI companies. (https://www.anthropic.com/news)

<details><summary>Writer's thinking</summary>

```text
Let me organize the facts into a coherent set of interview prep notes for a candidate interviewing at Anthropic. I need to:

1. Start with a 2-3 sentence summary
2. Group facts under short headings
3. Every line must cite its facts by number
4. End with 3-5 questions the candidate could ask
5. Output as JSON only

Let me group the facts:

**Summary**: Anthropic is a public benefit corporation building frontier AI systems (Claude) with a safety-first mission. They've grown rapidly to $5B+ revenue, raised $13B Series F, and went public at $83/share. They offer Claude via API and consumer subscriptions.

**What they do / Mission**: F1, F2, F3, F4, F5, F6, F9, F10

**Products**: F11, F12, F13, F14, F15, F20, F22, F23, F24

**Business & Scale**: F7, F8, F16, F17, F18, F19, F21, F25

**Recent News**: F22, F23, F24, F25, F26, F27, F28, F29

**Culture**: F6, F10, F9

Let me think about what's missing or conflicting:
- F15 mentions "Claude Sonnet 5.6" pricing at $2/$10 per million tokens
- F24 mentions "Claude Opus 5.6 and Claude Sonnet 5.6"
- F14 mentions "Claude 3.5 Haiku and Claude 3.5 Opus, planned for release later in the year of the 3.5 Sonnet launch"
- F18 mentions valuations going from $61.5B to $965B
- F19 and F25 both mention the IPO at $83/share - these agree

Let me check for disagreements:
- F16 says "By August 2025, Anthropic's run-rate revenue reached over $5 billion"
- F17 says "Series F fundraising of $13 billion at a $183 billion post-money valuation, led by ICONIQ"
- F18 says "$183 billion (September 2025)" for the Series F valuation
- These seem consistent (Series F in September 2025 at $183B, revenue over $5B by August 2025)

Actually, F16 says "By August 2025" and F17 says "Series F" - let me check if there's a timing issue. F18 says $183B was September 2025. F16 says revenue by August 2025. These aren't necessarily in conflict.

F15 mentions "Claude Sonnet 5.6" - and F24 mentions "Claude Opus 5.6 and Claude Sonnet 5.6". These seem consistent.

Let me structure the notes now:

Summary: 2-3 sentences covering what Anthropic is, their mission, and scale.

Sections:
1. Mission & Values (F1-F4, F9, F10)
2. Products & Customers (F5, F7, F8, F11-F15, F20, F22, F23, F24)
3. Business & Scale (F16-F18, F19, F21, F25)
4. Recent News & Safety (F26, F27, F28, F29)
5. Culture & Users (F6, F10, F9)

Questions to ask: 3-5 questions prompted by specific facts.

Let me write this out carefully, making sure every line cites facts and I don't add outside knowledge.

Let me reconsider the structure to avoid too much overlap:

1. **Mission & Safety** - F1, F2, F3, F4, F9, F10, F26, F27, F28, F29
2. **Products** - F5, F7, F8, F11, F12, F13, F14, F15, F20, F22, F23, F24
3. **Business & Scale** - F16, F17, F18, F19, F21, F25
4. **People & Culture** - F6, F9, F10
5. **Recent developments** - F22-F29

Actually, let me be more careful. Some facts fit multiple categories. I'll try to place each fact in one primary section but can reference across.

Let me draft:

Summary: Anthropic is a public benefit corporation building frontier AI systems (the Claude family) with a stated priority on safety, reliability, and interpretability (F1, F2, F3). The company has grown to over $5 billion in annualized revenue, completed a $13 billion Series F at a $183 billion valuation, and priced its IPO at $83 per share in November 2026 (F16, F17, F19). Its Claude models are available through a pay-per-token API and consumer subscription plans, serving enterprises, developers, and power users (F7, F20, F21).

Sections:

**Mission & Safety**
- Anthropic is a public benefit corporation dedicated to responsible development of advanced AI for humanity's long-term benefit, aiming for reliable, interpretable, and steerable frontier systems (F1, F2).
- The company positions itself as safety-first, seeking to ignite a "race to the top on safety" so competitors must build the safest systems (F3, F4).
- A core value called "Act for the global good" drives decisions that maximize long-run positive outcomes for humanity (F10).
- Anthropic collaborates with civil society, government, academia, nonprofits, and industry on safety (F9).
- In 2026, Anthropic updated its Responsible Scaling Policy to version 3.4, revising thresholds for automated R&D and internal Risk Report sharing (F26).
- Anthropic and OpenAI published a joint statement on cryptographic advances, including weaknesses found while testing unreleased models and support for post-quantum standards (F27).
- Anthropic granted employee-like access to METR, a nonprofit evaluating frontier AI models, and entered early discussions with organizations including Hugging Face (F28).
- Anthropic published seven policy principles advocating for independent evaluators embedded inside frontier AI companies (F29).

**Products & Customers**
- Claude is Anthropic's main product, translating research into practical tools for businesses, nonprofits, and civil society (F5).
- Claude 3.5 Sonnet was Anthropic's strongest vision model at its launch, surpassing Claude 3 Opus on vision benchmarks, especially for charts and graphs (F11).
- Artifacts, a feature on Claude.ai, displays generated code, documents, or website designs in a dedicated window alongside conversation (F12).
- Anthropic does not train its generative models on user-submitted data unless a user gives explicit permission (F13).
- The Claude 3.5 family includes Haiku and Opus variants planned for later release after Sonnet (F14).
- Claude Sonnet 5.6 is priced at $2 per million input tokens and $10 per million output tokens, with up to 95% savings via prompt caching and 50% via batch processing (F15).
- The revenue model includes a pay-per-token API and consumer Pro and Max subscription plans (F20).
- API customers use Claude for coding, marketing materials (4.7%), and processing business and recruitment data (1.9%) (F7, F8).
- Anthropic positions itself as the leading intelligence platform for enterprises, developers, and power users (F21).
- Claude Opus 4 and Claude Sonnet 4 were introduced as next-generation models for coding, advanced reasoning, and AI agents (F22).
- Claude Code reached general availability with support for background tasks via GitHub Actions and native integrations with VS Code and JetBrains (F23).
- Claude Opus 5.6 and Claude Sonnet 5.6 were announced as more intelligent models for coding, analysis, and visual work (F24).

**Business & Scale**
- By August 2025, run-rate revenue exceeded $5 billion, making Anthropic one of the fastest-growing technology companies in history (F16).
- Anthropic completed a $13 billion Series F at a $183 billion post-money valuation, led by ICONIQ (F17).
- Post-money valuations progressed from $61.5 billion (March 2025) to $183 billion (September 2025), $380 billion (February 2026), and $965 billion (May 2026) (F18).
- Anthropic's IPO priced at $83.00 per share on November 18, 2026 (F19).
- Anthropic closed its IPO of 1,127,000,000 shares of Class A common stock at $83.00 per share (F25).

**People & Culture**
- Anthropic defines its users broadly as customers, policy-makers, employees (called "Ants"), and anyone impacted by its technology (F6).
- Collaboration spans civil society, government, academia, nonprofits, and industry to promote safety across the field (F9).
- The value "Act for the global good" centers on maximizing positive long-run outcomes for humanity (F10).

**Questions to ask:**
- Given the "race to the top on safety" positioning, how does the team balance shipping fast (e.g., the rapid model iterations from 3.5 to 4 to 5.6) with safety commitments? (F3, F4, F22, F24)
- With revenue over $5B and an IPO just completed at $83/share, what does the next phase of growth look like for the engineering/product team? (F16, F19)
- How does the company's collaboration with external evaluators like METR and the Responsible Scaling Policy shape day-to-day engineering decisions? (F26, F28)
- The API serves coding, marketing, and data processing use cases; what's the team's vision for expanding beyond these? (F8)
- How does the "Act for the global good" value influence trade-offs in product prioritization? (F10)

Wait, I need to check: F19 says "November 18, 2026" and F25 says the IPO closed. These agree. No conflict.

Let me also check F15 vs F24: F15 mentions "Claude Sonnet 5.6" pricing, F24 mentions "Claude Opus 5.6 and Claude Sonnet 5.6" as announced. These are consistent.

F14 mentions "Claude 3.5 Haiku and Claude 3.5 Opus, planned for release later in the year of the 3.5 Sonnet launch." This is a historical fact about planning.

I think I'm good. Let me format as JSON now.

Actually, I should double-check: the instructions say "don't write any number, date or amount that isn't in the facts you name." Let me verify all numbers I use:
- $5 billion → F16 ✓
- $13 billion → F17 ✓
- $183 billion → F17, F18 ✓
- $61.5 billion → F18 ✓
- $380 billion → F18 ✓
- $965 billion → F18 ✓
- $83.00 → F19, F25 ✓
- November 18, 2026 → F19 ✓
- 1,127,000,000 shares → F25 ✓
- $2 per million input tokens → F15 ✓
- $10 per million output tokens → F15 ✓
- 95% cost savings → F15 ✓
- 50% with batch → F15 ✓
- 4.7% → F8 ✓
- 1.9% → F8 ✓
- August 2025 → F16 ✓
- March 2025 → F18 ✓
- September 2025 → F18 ✓
- February 2026 → F18 ✓
- May 2026 → F18 ✓
- version 3.4 → F26 ✓
- seven policy principles → F29 ✓

All good. Let me write the final JSON.
```

</details>

