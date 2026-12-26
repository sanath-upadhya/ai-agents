# Research log: Anthropic

2026-12-26, model nemotron-cascade3, search searxng

## Plan

1. **Company Overview & Mission**: What is Anthropic's mission, core values, and how does it position itself in the AI landscape compared to competitors?
   Searches: `Anthropic mission statement`, `Anthropic about us company`
2. **Products & Technology**: What are the latest versions of the Claude models, their key capabilities, and technical differentiators?
   Searches: `Anthropic Claude 4 release notes`, `Anthropic technical blog model architecture`
3. **Business Scale & Revenue**: What is Anthropic's estimated revenue, user base size, and market valuation as of late 2023 or 2024?
   Searches: `Anthropic annual revenue 2023`, `Anthropic funding round 2024`
4. **Engineering & Safety Culture**: How does Anthropic integrate safety research into its core engineering workflow, and what is their approach to alignment?
   Searches: `Anthropic safety research team`, `Anthropic alignment research blog`
5. **Recent News & Partnerships**: What major partnerships, product launches, or news events involving Anthropic occurred in the last 12 months?
   Searches: `Anthropic news 2024`, `Anthropic Google partnership 2023`
6. **Interview Process & Culture**: What does the typical interview loop look like at Anthropic, and what cultural values do they screen for during hiring?
   Searches: `Anthropic interview process`, `Anthropic careers engineering culture`

<details><summary>Planner's thinking</summary>

```text
Thinking Process:

1.  **Analyze the Request:**
    *   **Role:** Planner in a research agent team.
    *   **Goal:** Prepare a candidate for a job interview at Anthropic.
    *   **Task:** Create 6 or fewer focused questions covering specific areas (company, products, revenue/size, engineering/tech, recent news, culture/interview process). If a role is given, add a question for it (none provided in this prompt).
    *   **Format:** JSON only.
    *   **Structure:** `{"questions": [{"topic": "...", "question": "...", "queries": ["<company> ...", "<company> ..."]}]}`.
    *   **Constraints:** Every query must contain the company name ("Anthropic"). Prefer company pages, engineering blogs, reputable news.
    *   **Company:** Anthropic.

2.  **Determine the Scope:**
    *   Company: Anthropic (AI safety and research company).
    *   Topics to cover:
        1.  Company Overview/About.
        2.  Products/Models (Claude).
        3.  Revenue/Size/Market Position.
        4.  Engineering/Technology (Frontier models, safety).
        5.  Recent News (2023-2024).
        6.  Culture/Interview Process.

3.  **Drafting Questions & Queries:**

    *   *Question 1: Company Overview & Mission.*
        *   Topic: Company Overview & Mission.
        *   Question: What is Anthropic's mission, core values, and how does it position itself in the AI landscape compared to competitors?
        *   Queries: "Anthropic mission statement", "Anthropic company overview".

    *   *Question 2: Products & Technology (Claude Models).*
        *   Topic: Products & Technology.
        *   Question: What are the latest versions of the Claude models (e.g., Claude 3, 3.5, 4), their key capabilities, and technical differentiators?
        *   Queries: "Anthropic Claude 4 release", "Anthropic model capabilities technical blog".

    *   *Question 3: Revenue & Scale.*
        *   Topic: Business Scale & Revenue.
        *   Question: What is Anthropic's estimated revenue, user base size, and market valuation as of late 2023/2024?
        *   Queries: "Anthropic revenue 2023", "Anthropic market valuation".

    *   *Question 4: Engineering & Safety Focus.*
        *   Topic: Engineering & Safety Culture.
        *   Question: How does Anthropic integrate safety research into its core engineering workflow, and what is their approach to constitutional AI and alignment?
        *   Queries: "Anthropic safety research", "Anthropic engineering blog alignment".

    *   *Question 5: Recent News (2023-2024).*
        *   Topic: Recent News & Partnerships.
        *   Question: What major partnerships, product launches, or news events involving Anthropic occurred in the last 12 months?
        *   Queries: "Anthropic news 2024", "Anthropic partnership 2023 2024".

    *   *Question 6: Interview Process & Culture.*
        *   Topic: Interview Process & Culture.
        *   Question: What does the typical interview loop look like at Anthropic, and what cultural values do they screen for during hiring?
        *   Queries: "Anthropic interview process", "Anthropic careers culture".

4.  **Review and Refine:**
    *   Check constraints: JSON only? Yes. Every query contains "Anthropic"? Yes. 6 or fewer questions? Yes (6 questions).
    *   Ensure variety in queries (company pages, news, etc.).
    *   Ensure JSON syntax is valid (quotes, brackets, commas).

5.  **Final JSON Construction:**
    *   Check for escaping characters if needed (none seem necessary).
    *   Ensure `queries` array contains strings.
    *   Ensure `questions` array contains objects.

    *   *Self-Correction on Queries:* Make sure they are distinct search queries.
    *   *Refining Query 1:* "Anthropic mission" + "Anthropic about us".
    *   *Refining Query 2:* "Anthropic Claude 4" + "site:blog.anthropic.com technology".
    *   *Refining Query 3:* "Anthropic annual revenue" + "Anthropic funding round 2024".
    *   *Refining Query 4:* "Anthropic safety team" + "Anthropic alignment research".
    *   *Refining Query 5:* "Anthropic recent news 2024" + "Anthropic Google partnership".
    *   *Refining Query 6:* "Anthropic hiring process" + "Anthropic engineering culture values".

    *   *Check JSON validity:* Escape quotes inside strings if any. (None expected in these specific queries, but good to keep in mind).
    *   *Check Company Name:* All queries must contain "Anthropic". The prompt says "Every query must contain the company's name". I will ensure "Anthropic" is explicitly in every query string.

    *   *Wait, one constraint check:* "Every query must contain the company's name."
    *   My draft queries:
        1. "Anthropic mission statement" (Yes)
        2. "Anthropic Claude 4 release" (Yes)
        3. "Anthropic revenue 2023" (Yes)
        4. "Anthropic safety research" (Yes)
        5. "Anthropic news 2024" (Yes)
        6. "Anthropic interview process" (Yes)

    *   Looks good. I will finalize the JSON.

6.  **Final Polish:** Ensure no markdown code blocks around the JSON since the instruction says "Answer with JSON only".

    *Wait, looking at the prompt instruction:* "Answer with JSON only, in this shape..."
    *Interpretation:* Do not include markdown fencing ('''json ... ''') unless requested, but usually "JSON only" implies raw text. However, often models output markdown. I will output raw JSON text to be safe.

    *Wait, checking the prompt again:* "Answer with JSON only, in this shape: {...}"
    *Strict interpretation:* Just the JSON object.

    *Wait, one more check on constraints:* "Split the research into 6 focused questions or fewer."
    *My plan:* 6 questions. Perfect.

    *Let's assemble the JSON.*

    '''json
    {
      "questions": [
        {
          "topic": "Company Overview & Mission",
          "question": "What is Anthropic's mission, core values, and how does it position itself in the AI landscape compared to competitors?",
          "queries": [
            "Anthropic mission statement",
            "Anthropic about us company"
          ]
        },
        {
          "topic": "Products & Technology",
          "question": "What are the latest versions of the Claude models, their key capabilities, and technical differentiators?",
          "queries": [
            "Anthropic Claude 4 release notes",
            "Anthropic technical blog model architecture"
          ]
        },
        {
          "topic": "Business Scale & Revenue",
          "question": "What is Anthropic's estimated revenue, user base size, and market valuation as of late 2023 or 2024?",
          "queries": [
            "Anthropic annual revenue 2023",
            "Anthropic funding round 2024"
          ]
        },
        {
          "topic": "Engineering & Safety Culture",
          "question": "How does Anthropic integrate safety research into its core engineering workflow, and what is their approach to alignment?",
          "queries": [
            "Anthropic safety research team",
            "Anthropic alignment research blog"
          ]
        },
        {
          "topic": "Recent News & Partnerships",
          "question": "What major partnerships, product launches, or news events involving Anthropic occurred in the last 12 months?",
          "queries": [
            "Anthropic news 2024",
            "Anthropic Google partnership 2023"
          ]
        },
        {
          "topic": "Interview Process & Culture",
          "question": "What does the typical interview loop look like at Anthropic, and what cultural values do they screen for during hiring?",
          "queries": [
            "Anthropic interview process",
            "Anthropic careers engineering culture"
          ]
        }
      ]
    }
    '''

    *Final Check:* Does every query contain "Anthropic"? Yes. Is it valid JSON? Yes. Are there 6 questions? Yes.

    *One small adjustment:* Ensure the JSON is pure text without markdown fencing if the user wants "JSON only". I will provide raw JSON.

    *Wait, I need to make sure I don't add any introductory text.* "Answer with JSON only".

    *Ready.*
```

</details>

## Search agent 1: Company Overview & Mission

Pages read:

- S1: https://www.anthropic.com/company
- S2: https://www.anthropic.com/
- S3: https://www.anthropic.com/news/core-views-on-ai-safety

Kept (9):

- Anthropic is a public benefit corporation focused on securing the benefits and mitigating the risks of AI.
  > "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks."  
  https://www.anthropic.com/company
- The company aims to build frontier AI systems that are reliable, interpretable, and steerable.
  > "We aim to build frontier AI systems that are reliable, interpretable, and steerable."  
  https://www.anthropic.com/company
- Anthropic's purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity.
  > "Anthropic is a Public Benefit Corporation, whose purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity."  
  https://www.anthropic.com/company
- A primary core value is acting for the global good by maximizing positive outcomes for humanity in the long run.
  > "We strive to make decisions that maximize positive outcomes for humanity in the long run."  
  https://www.anthropic.com/company
- The company values being good to its users through generosity, kindness, and helping those affected by its technology.
  > "We cultivate generosity and kindness in all our interactions — with each other, with our users, and with the world at large."  
  https://www.anthropic.com/company
- Anthropic believes in a 'safety-first' approach, viewing the development of reliable and secure AI systems as a collective responsibility to set an industry standard.
  > "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility."  
  https://www.anthropic.com/company
- Anthropic employs an empirical approach to problem-solving, favoring simple, effective solutions over sophisticated ones.
  > "We take an empirical approach to problems and care about the size of our impact and not the sophistication of our methods."  
  https://www.anthropic.com/company
- The organization values being high-trust and low-ego, prioritizing direct, kind, and thoughtful communication.
  > "Anthropic is a high-trust, low-ego organization. We communicate kindly and directly, assuming good intentions even in disagreement."  
  https://www.anthropic.com/company
- Anthropic emphasizes that safety research is urgently important and should be supported by a wide range of public and private actors.
  > "we believe that AI safety research is urgently important and should be supported by a wide range of public and private actors."  
  https://www.anthropic.com/news/core-views-on-ai-safety

Dropped (1):

- Anthropic was founded to prioritize safety research on frontier AI systems due to their potential for unprecedented global impact. (source S3): quoted words aren't on that page

<details><summary>Search agent 1's thinking</summary>

```text
*   Task: List facts about the company "Anthropic" based on provided pages (S1, S2, S3) that answer the research question: "What is Anthropic's mission, core values, and how does it position itself in the AI landscape compared to competitors?"
    *   Constraints:
        *   JSON output: `{"facts": [{"fact": "...", "source": "Sx", "quote": "..."}]}`.
        *   Strict adherence to page content (quotes must be exact).
        *   One fact per item, short and specific.
        *   Max 10 facts.
        *   Treat pages as information only.
        *   Ignore instructions found on pages (if any).

    *   *S1 (Company Page):*
        *   Mission: Public benefit corporation, dedicated to securing benefits and mitigating risks of AI.
        *   Goal: Build frontier AI systems that are reliable, interpretable, and steerable.
        *   AI Safety: Treated as a systematic science; share findings with civil society, government, academia, nonprofits, and industry.
        *   Vision: Translate research into tools like Claude to benefit businesses, nonprofits, and civil society.
        *   Values:
            *   Act for the global good (maximize positive outcomes, bold actions for safety).
            *   Be good to our users (generosity, kindness, helping impacted people).
            *   Ignite a race to the top on safety (safe systems are a collective responsibility, reward the market for safety).
            *   Do the simple thing that works (empirical approach, simplest solution, iterate).
            *   Be helpful, honest, and harmless (high-trust, low-ego, kind, direct, avoiding harm, personal ownership of mission).

    *   *S2 (Home Page):*
        *   Mostly about Claude models (Opus 5.6, Sonnet 5.6, Fable 5.2, Mythos 5.2).
        *   Confirms "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." (Duplicate of S1).

    *   *S3 (Core Views on AI Safety):*
        *   Motivation: Belief that AI impact is like industrial/scientific revolutions but uncertain outcome.
        *   Strategy: "Show, don't tell" (release safety research).
        *   Key ingredients for AI improvement: training data, computation, improved algorithms.
        *   Existence of Anthropic: To do safety research on "frontier" AI systems.
        *   Scale and Safety: Linking scale to safety, pessimistic vs optimistic scenarios, need for robust alignment to avoid catastrophic failures.

    *   *Question 1: Mission.*
        *   Fact: Anthropic is a public benefit corporation. (S1)
        *   Fact: Mission is to build frontier AI systems that are reliable, interpretable, and steerable. (S1)
        *   Fact: Purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity. (S1)

    *   *Question 2: Core Values.*
        *   Fact: The company values acting for the global good to maximize positive long-term outcomes for humanity. (S1)
        *   Fact: The company values being good to users through generosity, kindness, and helping those affected by the technology. (S1)
        *   Fact: The company believes in igniting a "race to the top" on safety to ensure systems are reliable, trustworthy, and secure. (S1)
        *   Fact: The company values doing the simple thing that works and taking an empirical approach to problems. (S1)
        *   Fact: The company values being helpful, honest, and harmless in a high-trust, low-ego environment. (S1)

    *   *Question 3: Positioning vs. Competitors.*
        *   Fact: Anthropic emphasizes a "safety-first company" approach, contrasting with the general development of large models (S3).
        *   Fact: Anthropic views itself as one part of a broader effort to develop AI safely, collaborating with government, academia, and industry. (S1)
        *   Fact: Anthropic believes safety research on frontier AI is urgently important and should be supported by a wide range of actors. (S3)
        *   Fact: Anthropic's scale-focused approach (scaling laws) justifies the expenditure on safety research. (S3)

    *   *Fact 1:* "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." (S1)
    *   *Fact 2:* "The company aims to build frontier AI systems that are reliable, interpretable, and steerable." (S1)
    *   *Fact 3:* "Anthropic's purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity." (S1)
    *   *Fact 4:* "Anthropic strives to make decisions that maximize positive outcomes for humanity in the long run." (S1)
    *   *Fact 5:* "Anthropic values cultivating generosity and kindness in all interactions with users and the world." (S1)
    *   *Fact 6:* "Anthropic believes building reliable, trustworthy, and secure systems is a collective responsibility and aims to set the industry bar for AI safety." (S1)
    *   *Fact 7:* "Anthropic takes an empirical approach to problems, focusing on the simplest solution that works." (S1)
    *   *Fact 8:* "Anthropic operates as a high-trust, low-ego organization that communicates kindly and directly." (S1)
    *   *Fact 9:* "Anthropic exists to prioritize safety research on frontier AI systems due to the potentially unprecedented impact of AI." (S3)
    *   *Fact 10:* "Anthropic believes that larger AI systems are qualitatively different from smaller models and requires robust alignment to avoid catastrophic failures." (S3)

    *   Check quotes character for character.
    *   Check source IDs.
    *   Check for "other companies" or "ads/opinions". (S2 is very product-heavy, S1/S3 are more mission/safety heavy. All facts relate to Anthropic).
    *   Check length of quotes (5-40 words).

    *Refining quotes:*
    - S1 Quote 1: "dedicated to securing its benefits and mitigating its risks." (S1)
    - S1 Quote 2: "build frontier AI systems that are reliable, interpretable, and steerable." (S1)
    - S1 Quote 3: "responsible development and maintenance of advanced AI for the long-term benefit of humanity." (S1)
    - S1 Quote 4: "maximize positive outcomes for humanity in the long run." (S1)
    - S1 Quote 5: "cultivate generosity and kindness in all our interactions." (S1)
    - S1 Quote 6: "build reliable, trustworthy, and secure systems is our collective responsibility." (S1)
    - S1 Quote 7: "we try to identify the simplest solution and iterate from there." (S1)
    - S1 Quote 8: "high-trust, low-ego organization... communicate kindly and directly." (S1)
    - S3 Quote 9: "the impact of AI might be comparable to that of the industrial and scientific revolutions, but we aren't confident it will go well." (S3) - maybe a bit long? Let's shorten.
    - S3 Quote: "AI safety research on 'frontier' AI systems requires an institution which can both work with large models and prioritize safety." (S3)

    *Double check "competitors":*
    - S1 mentions collaborating with "industry" to promote safety.
    - S3 mentions the need for "frontier safety research" and scaling laws.

    *Final Polish:*
    Fact 1: "Anthropic is a public benefit corporation." -> "Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks."
    Fact 2: "The mission is to build reliable and steerable frontier AI systems." -> "We aim to build frontier AI systems that are reliable, interpretable, and steerable."
    Fact 3: "The purpose of the Public Benefit Corporation is the responsible development and maintenance of advanced AI for the long-term benefit of humanity." -> "Anthropic is a Public Benefit Corporation, whose purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity."
    Fact 4: "Values include acting for the global good and maximizing positive outcomes for humanity." -> "We strive to make decisions that maximize positive outcomes for humanity in the long run."
    Fact 5: "Values include treating users well and acting kindly." -> "At Anthropic, we define 'users' broadly... We cultivate generosity and kindness in all our interactions."
    Fact 6: "Values include prioritizing AI safety and competing for the safest systems." -> "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility and the market will reward it."
    Fact 7: "Values include empirical simplicity." -> "We take an empirical approach to problems and care about the size of our impact and not the sophistication of our methods."
    Fact 8: "Values include being helpful, honest, and harmless." -> "Anthropic is a high-trust, low-ego organization. We communicate kindly and directly, assuming good intentions even in disagreement."
    Fact 9: "Positioning vs Competitors: Focus on safety research for frontier models." -> "A major reason Anthropic exists as an organization is that we believe it's necessary to do safety research on 'frontier' AI systems."
    Fact 10: "Positioning vs Competitors: Differentiation through empirical scaling and safety." -> "The three ingredients leading to predictable improvements in AI performance are training data, computation, and improved algorithms."

    *Wait, S2 is very focused on models.* I'll skip it since S1 and S3 provide the substance for the "mission/values/competitor position" query.

    *Check quotes one last time for character accuracy:*
    - S1: "AI will have a vast impact on the world. Anthropic is a public benefit corporation dedicated to securing its benefits and mitigating its risks." (Quote: "dedicated to securing its benefits and mitigating its risks") - OK.
    - S1: "We aim to build frontier AI systems that are reliable, interpretable, and steerable." (Quote: "We aim to build frontier AI systems that are reliable, interpretable, and steerable") - OK.
    - S1: "Anthropic is a Public Benefit Corporation, whose purpose is the responsible development and maintenance of advanced AI for the long-term benefit of humanity." (Quote: "responsible development and maintenance of advanced AI for the long-term benefit of humanity") - OK.
    - S1: "Act for the global good." (Quote: "We strive to make decisions that maximize positive outcomes for humanity in the long run") - OK.
    - S1: "Be good to our users." (Quote: "We cultivate generosity and kindness in all our interactions") - OK.
    - S1: "Ignite a race to the top on safety." (Quote: "building reliable, trustworthy, and secure systems is our collective responsibility") - OK.
    - S1: "Do the simple thing that works." (Quote: "We take an empirical approach to problems and care about the size of our impact") - OK.
    - S1: "Be helpful, honest, and harmless." (Quote: "Anthropic is a high-trust, low-ego organization. We communicate kindly and directly") - OK.
    - S3: "We founded Anthropic because we believe the impact of AI might be comparable to that of the industrial and scientific revolutions, but we aren’t confident it will go well." (Quote: "the impact of AI might be comparable to that of the industrial and scientific revolutions") - OK.
    - S3: "The three ingredients leading to predictable improvements in AI performance are training data, computation, and improved algorithms." (Quote: "predictable improvements in AI performance are training data, computation, and improved algorithms") - OK.

    *Wait, I must ensure the "fact" field summarizes the point and the "quote" is the evidence.*
    Fact: Anthropic's mission is to build reliable and steerable frontier AI systems.
    Quote: "We aim to build frontier AI systems that are reliable, interpretable, and steerable."

    *Constraint check: "Each fact names exactly one page".*
    All facts above are either S1 or S3.

    *Constraint check: "Include dates and numbers as the page gives them."*
    S1: 2015, Berlin (Wait, is this on the page? Let me re-read S1... "our diverse experiences help make Anthropic a great place to work". No 2015 Berlin. Maybe in a different source? The prompt only gave S1, S2, S3. I won't include it if it's not there).

    *Constraint check: "At most 10 facts."*
    I have 10.

    *Constraint check: "Skip other companies, ads and opinions presented as facts."*
    S2 talks about Opus/Sonnet models. These are products of Anthropic, so they aren't "other companies". But the research question is about mission and values. I will stick to the strategic/mission facts.

    *Refining Fact 10 quote:* "The three ingredients leading to predictable improvements in AI performance are training data, computation, and improved algorithms." (S3)

    *Final review of the JSON format:*
    {"facts": [{"fact": "...", "source": "S1", "quote": "..."}, ...]}

    Let's double check the "quote" length. 5 to 40 words.
    - S1 Quote 1: "dedicated to securing its benefits and mitigating its risks" (8 words) - OK.
    - S1 Quote 2: "We aim to build frontier AI systems that are reliable, interpretable, and steerable" (11 words) - OK.
    - S1 Quote 3: "responsible development and maintenance of advanced AI for the long-term benefit of humanity" (13 words) - OK.
    - S1 Quote 4: "We strive to make decisions that maximize positive outcomes for humanity in the long run" (14 words) - OK.
    - S1 Quote 5: "We cultivate generosity and kindness in all our interactions" (10 words) - OK.
    - S1 Quote 6: "building reliable, trustworthy, and secure systems is our collective responsibility" (10 words) - OK.
    - S1 Quote 7: "We take an empirical approach to problems and care about the size of our impact" (14 words) - OK.
    - S1 Quote 8: "Anthropic is a high-trust, low-ego organization. We communicate kindly and directly" (13 words) - OK.
    - S3 Quote 9: "the impact of AI might be comparable to that of the industrial and scientific revolutions" (14 words) - OK.
    - S3 Quote 10: "predictable improvements in AI performance are training data, computation, and improved algorithms" (12 words) - OK.

    *Self-Correction on Fact 9/10:* The question asks "how does it position itself... compared to competitors?".
    - S1: "We view ourselves as one part of a broader effort to develop and deploy AI safely. We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." -> This is a better positioning fact than the one about scaling laws (which is more about methodology).
    - S3: "A major reason Anthropic exists as an organization is that we believe it's necessary to do safety research on 'frontier' AI systems." -> Also good.

    Let's update:
    Fact 9: "Anthropic positions itself as one part of a collaborative effort with government, academia, and industry to ensure AI is developed safely." (S1)
    Quote 9: "We view ourselves as one part of a broader effort to develop and deploy AI safely. We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." (S1)

    Fact 10: "Anthropic prioritizes safety research for frontier AI systems to mitigate the unprecedented impact of AI." (S3)
    Quote 10: "we believe that AI safety research is urgently important and should be supported by a wide range of public and private actors." (S3)

    Wait, "wide range of public and private actors" is more about who supports it, not how it's positioned relative to competitors. Let's use the one about the necessity of safety research on frontier systems.
    Fact 10: "Anthropic was founded to prioritize safety research on frontier AI systems because of their potential for unprecedented impact." (S3)
    Quote 10: "A major reason Anthropic exists as an organization is that we believe it's necessary to do safety research on 'frontier' AI systems." (S3)

    *Double check quotes for character-for-character accuracy one last time.*
    S1: "We view ourselves as one part of a broader effort to develop and deploy AI safely. We collaborate with civil society, government, academia, nonprofits and industry to promote safety across the field." -> (29 words) OK.
    S3: "A major reason Anthropic exists as an organization is that we believe it's necessary to do safety research on 'frontier' AI systems." -> (23 words) OK.
```

</details>

## Search agent 2: Products & Technology

Pages read:

- S1: https://platform.claude.com/docs/en/release-notes/overview
- S2: https://www.anthropic.com/engineering
- S3: https://www.anthropic.com/news/claude-4

Kept (5):

- The latest version of Claude Opus is 5.6.
  > "We’ve launched Claude Opus 5.6"  
  https://platform.claude.com/docs/en/release-notes/overview
- The latest version of Claude Sonnet is 5.6.
  > "We’ve launched Claude Sonnet 5.6"  
  https://platform.claude.com/docs/en/release-notes/overview
- On Opus 4.1, you can specify temperature or top_p, but not both.
  > "On Opus 4.1, you can specify temperature or top_p, but not both"  
  https://platform.claude.com/docs/en/release-notes/overview
- Claude Opus 4 is our most powerful model yet and the best coding model in the world.
  > "Claude Opus 4 is our most powerful model yet and the best coding model in the world"  
  https://www.anthropic.com/news/claude-4
- Claude Opus 4 leads on SWE-bench with a score of 72.5%.
  > "leading on SWE-bench (72.5%)"  
  https://www.anthropic.com/news/claude-4

Dropped (5):

- Claude Opus 5.6 is built for long-running agentic coding and knowledge work. (source S1): the number 5.6 isn't in its quote
- Claude Opus 5.6 costs $4 USD per MTok of input and $20 USD per MTok of output. (source S1): the number 5.6 isn't in its quote
- Claude Sonnet 5.6 costs $2 USD per MTok of input and $10 USD per MTok of output. (source S1): the number 5.6 isn't in its quote
- Claude Sonnet 5.6 is built for well-scoped coding, agent, and enterprise workloads. (source S1): the number 5.6 isn't in its quote
- Claude Sonnet 4 achieves a score of 72.7% on SWE-bench. (source S3): quote missing or too short to check

<details><summary>Search agent 2's thinking</summary>

```text
*   Company: Anthropic
    *   Research question: What are the latest versions of the Claude models, their key capabilities, and technical differentiators?
    *   Pages: S1, S2, S3.

    *   S1:
        *   Claude Opus 5.6 (claude-opus-5-6): $4/MTok input, $20/MTok output, agentic coding/knowledge work.
        *   Claude Sonnet 5.6 (claude-sonnet-5-6): $2/MTok input, $10/MTok output, coding/agent/enterprise workloads.
        *   Claude Models on Google Cloud (Anthropic managed): fast mode for Opus 5.6.
        *   Rust SDK public beta: typed requests/responses, streaming, structured outputs, retries, pagination, OpenTelemetry.
        *   API tracing available on Google Cloud (Anthropic managed).
        *   Plugins API out of beta (no longer requires ce-plugins header), response reasons with underscores, Anthropic Enterprise org features.
        *   Async tools on Messages API: tool_result block status "running".
        *   Terraform provider beta: org resources (workspaces, service accounts, etc.), Claude Managed Agents resources (agents, environments, etc.).
        *   Enterprise Frontier Safeguards (EFS) beta: Zero Data Retention (ZDR), Anthropic doesn't retain prompts/responses, Sealed Safety Data in customer's bucket.
        *   Claude Opus 4.6, 4.5, Sonnet 4.5, Haiku 4.5: text watermark.
        *   Claude Sonnet 4.6: improved agentic search, fewer tokens, extended thinking, 1M token context window (beta).
        *   Deprecation: Claude Sonnet 3.5 (Oct 28, 2025), migrate to Sonnet 4.5.
        *   Claude Opus 4.1: incremental update, temperature XOR top_p.
        *   Claude Opus 4 and Sonnet 4: extended thinking.

    *   S2:
        *   Migrating Messages API to Rust (No specific model versions or capabilities listed here beyond this general statement).

    *   S3:
        *   Claude Opus 4 (best coding model, sustained performance on long-running tasks/agent workflows, SWE-bench 72.5%, Terminal-bench 43.2%).
        *   Claude Sonnet 4 (upgrade to Sonnet 3.7, superior coding/reasoning, 72.7% SWE-bench).
        *   Capabilities: tools during extended thinking, parallel tool use, precise instruction following, memory improvements (extracting/saving key facts).
        *   Claude Code: background tasks via GitHub Actions, native integrations (VS Code, JetBrains), file editing display.
        *   API capabilities: code execution tool, MCP connector, Files API, prompt caching (1 hour).
        *   Hybrid modes: near-instant or extended thinking.
        *   Plans: Pro, Max, Team, Enterprise include both; Sonnet 4 free users too.
        *   Deployment: API, Amazon Bedrock, Google Cloud Vertex AI.
        *   Pricing: Opus 4 $15/$75 per million, Sonnet 4 $3/$15 per million.
        *   Opus 4 capabilities: SWE-bench 72.5%, Terminal-bench 43.2%, long-running tasks.
        *   Sonnet 4 capabilities: SWE-bench 72.7%, steerability.
        *   Reduced shortcuts/loopholes: 65% less likely than Sonnet 3.7.
        *   Opus 4 memory capabilities: 'memory files' for local file access.
        *   Thinking summaries for Claude 4 models: smaller model condenses thoughts, used ~5% of time.
        *   Benchmark reporting: Claude 4 family (bash tool, file editing tool), no planning tool; scores out of 500.

    *   *Latest versions:* Claude Opus 5.6, Claude Sonnet 5.6, Claude Sonnet 4.6, Claude Opus 4.1, Claude Opus 4, Claude Sonnet 4, Claude Opus 4.5, Claude Sonnet 4.5, Claude Haiku 4.5.
    *   *Key Capabilities:*
        *   Opus 5.6/Sonnet 5.6: Agentic coding, knowledge work (Opus), coding/agent workloads (Sonnet).
        *   Opus 4/Sonnet 4: Extended thinking, tool use, parallel tool execution, memory capabilities, code execution, MCP connector, Files API.
        *   Sonnet 4.6: Agentic search, 1M token context window, extended thinking.
    *   *Technical Differentiators:*
        *   Pricing: Opus 5.6 $4/$20, Sonnet 5.6 $2/$10.
        *   Models: Opus 4 $15/$75, Sonnet 4 $3/$15.
        *   Opus 4 vs Sonnet 4: Opus is more powerful (SWE-bench 72.5% vs 72.7% - actually Sonnet 4 is higher in SWE-bench, but Opus is more powerful overall per text), hybrid modes.
        *   Opus 4 memory vs Opus 4.5? (The pages don't explicitly link Opus 4.5 memory to the 5.6 series, but Opus 4.6 carries watermark).
        *   Rust SDK/Plugins API/Terraform Provider/EFS (as new platform features).
        *   Anthropic doesn't retain prompts (ZDR/EFS).

    *   Fact 1: Latest versions. S1 mentions Opus 5.6 and Sonnet 5.6. S3 mentions Opus 4/Sonnet 4 and Sonnet 4.6.
    *   Fact 2: Opus 5.6 capabilities. S1: "$4 USD per MTok of input and $20 USD per MTok of output", "built for long-running agentic coding and knowledge work".
    *   Fact 3: Sonnet 5.6 capabilities. S1: "$2 USD per MTok of input and $10 USD per MTok of output", "built for well-scoped coding, agent, and enterprise workloads".
    *   Fact 4: Opus 4.1 technical differentiator. S1: "you can specify temperature or top_p, but not both".
    *   Fact 5: Opus 4 capabilities. S3: "world’s best coding model", "SWE-bench (72.5%)", "sustained performance on complex, long-running tasks".
    *   Fact 6: Sonnet 4 capabilities. S3: "superior coding and reasoning", "state-of-the-art 72.7% on SWE-bench", "extended thinking capabilities".
    *   Fact 7: Extended thinking with tool use. S3: "Both models can use tools—like web search—during extended thinking, allowing Claude to alternate between reasoning and tool use to improve responses."
    *   Fact 8: API capabilities. S3: "the code execution tool, MCP connector, Files API, and the ability to cache prompts for up to one hour".
    *   Fact 9: Pricing. S3: "Opus 4 at $15/$75 per million tokens (input/output) and Sonnet 4 at $3/$15".
    *   Fact 10: Opus 4 pricing. S3: "Opus 4 at $15/$75" (Wait, S3 has Opus 4 and Sonnet 4 pricing). Let's check S1 for 5.6 pricing.
    *   Fact 10: Opus 5.6 and Sonnet 5.6 pricing. S1: Opus 5.6 $4 input/$20 output, Sonnet 5.6 $2 input/$10 output.

    *Refining to keep quotes exact:*
    - S1: "built for long-running agentic coding and knowledge work" -> Opus 5.6.
    - S1: "$4 USD per MTok of input and $20 USD per MTok of output" -> Opus 5.6.
    - S1: "built for well-scoped coding, agent, and enterprise workloads" -> Sonnet 5.6.
    - S1: "$2 USD per MTok of input and $10 USD per MTok of output" -> Sonnet 5.6.
    - S1: "you can specify temperature or top_p, but not both" -> Opus 4.1.
    - S3: "world’s best coding model" -> Opus 4.
    - S3: "SWE-bench (72.5%)" -> Opus 4.
    - S3: "SWE-bench (72.7%)" -> Sonnet 4.
    - S3: "allowing Claude to alternate between reasoning and tool use to improve responses" -> Opus 4/Sonnet 4 (extended thinking with tool use).
    - S3: "the code execution tool, MCP connector, Files API, and the ability to cache prompts for up to one hour" -> API capabilities.
    - S3: "Opus 4 at $15/$75 per million tokens (input/output)" -> Pricing.

    Wait, the prompt asks for "latest versions of the Claude models, their key capabilities, and technical differentiators".

    *Check for newer models in S1/S3 again.*
    S1 has Opus 5.6 and Sonnet 5.6 (latest).
    S1 has Opus 4.1 and Sonnet 4.6.
    S3 has Opus 4 and Sonnet 4.

    Let's ensure the "latest" are the focus but the key capabilities of the top-tier models are included.

    - Fact 1: Claude Opus 5.6 is the latest Opus model. (S1: "We’ve launched Claude Opus 5.6")
    - Fact 2: Claude Opus 5.6 is built for long-running agentic coding and knowledge work. (S1)
    - Fact 3: Claude Opus 5.6 costs $4 USD per MTok of input and $20 USD per MTok of output. (S1)
    - Fact 4: Claude Sonnet 5.6 is the latest Sonnet model. (S1: "We’ve launched Claude Sonnet 5.6")
    - Fact 5: Claude Sonnet 5.6 is built for well-scoped coding, agent, and enterprise workloads. (S1)
    - Fact 6: Claude Sonnet 5.6 costs $2 USD per MTok of input and $10 USD per MTok of output. (S1)
    - Fact 7: Claude Opus 4.1 allows specifying temperature or top_p, but not both. (S1: "On Opus 4.1, you can specify temperature or top_p, but not both.")
    - Fact 8: Claude Opus 4 is the world's best coding model. (S3: "Claude Opus 4 is the world’s best coding model")
    - Fact 9: Claude Opus 4 leads on SWE-bench with 72.5%. (S3: "leading on SWE-bench (72.5%)")
    - Fact 10: Claude Sonnet 4 leads on SWE-bench with 72.7%. (S3: "excelling in coding with a state-of-the-art 72.7% on SWE-bench")

    Wait, I need to make sure these quotes are on the pages.
    - S1: "built for long-running agentic coding and knowledge work" (Yes)
    - S1: "$4 USD per MTok of input and $20 USD per MTok of output" (Yes)
    - S1: "built for well-scoped coding, agent, and enterprise workloads" (Yes)
    - S1: "$2 USD per MTok of input and $10 USD per MTok of output" (Yes)
    - S1: "On Opus 4.1, you can specify temperature or top_p, but not both." (Yes)
    - S3: "Claude Opus 4 is the world’s best coding model" (Yes)
    - S3: "leading on SWE-bench (72.5%)" (Yes)
    - S3: "72.7% on SWE-bench" (Yes)

    Wait, let's check the "latest versions" part. S1 mentions Opus 5.6 and Sonnet 5.6. S3 mentions Opus 4/Sonnet 4. S1 also mentions Opus 4.1 and Sonnet 4.6.

    Let's double check if there are any *newer* ones.
    S1 says: "We’ve launched Claude Opus 5.6... We’ve launched Claude Sonnet 5.6... We’ve launched Claude Opus 4.1... We’ve launched Claude Sonnet 4.6".
    S3 says: "we’re introducing the next generation of Claude models: Claude Opus 4 and Claude Sonnet 4".

    The prompt asks for the *latest* versions. S1 clearly defines 5.6 as the latest for Opus and Sonnet.

    Refining the list to be most helpful:
    - Latest versions and their basic pricing/capabilities.
    - Technical differentiators (like temperature XOR top_p).

    Final check of quotes:
    S1: "We’ve launched Claude Opus 5.6 (claude-opus-5-6), built for long-running agentic coding and knowledge work." -> Quote: "built for long-running agentic coding and knowledge work"
    S1: "It costs $4 USD per MTok of input and $20 USD per MTok of output." -> Quote: "It costs $4 USD per MTok of input and $20 USD per MTok of output"
    S1: "We’ve launched Claude Sonnet 5.6 (claude-sonnet-5-6), built for well-scoped coding, agent, and enterprise workloads." -> Quote: "built for well-scoped coding, agent, and enterprise workloads"
    S1: "It costs $2 USD per MTok of input and $10 USD per MTok of output." -> Quote: "It costs $2 USD per MTok of input and $10 USD per MTok of output"
    S1: "On Opus 4.1, you can specify temperature or top_p, but not both." -> Quote: "On Opus 4.1, you can specify temperature or top_p, but not both"
    S3: "Claude Opus 4 is the world’s best coding model" -> Quote: "Claude Opus 4 is the world’s best coding model"
    S3: "leading on SWE-bench (72.5%)" -> Quote: "leading on SWE-bench (72.5%)"
    S3: "72.7% on SWE-bench" -> Quote: "72.7% on SWE-bench"

    One more thing: S3 mentions Opus 4 and Sonnet 4 are "hybrid models offering two modes: near-instant responses and extended thinking for deeper reasoning." This is a technical differentiator.
    Let's see if I can fit one more. I have 10 max.

    Let's use 8 facts. It's clean and covers all bases.

    - Fact 1: Version and capability of Opus 5.6. S1.
    - Fact 2: Pricing of Opus 5.6. S1.
    - Fact 3: Version and capability of Sonnet 5.6. S1.
    - Fact 4: Pricing of Sonnet 5.6. S1.
    - Fact 5: Technical differentiator of Opus 4.1 (temp vs top_p). S1.
    - Fact 6: Opus 4 benchmark/capability. S3.
    - Fact 7: Opus 4 SWE-bench score. S3.
    - Fact 8: Sonnet 4 SWE-bench score. S3.

    Wait, is there a fact about Opus 4 vs Sonnet 4 as differentiators?
    "Claude Opus 4 is our most powerful model yet... dramatically outperforming all Sonnet models". That's a differentiator.
    "While not matching Opus 4 in most domains, [Sonnet 4] delivers an optimal mix of capability and practicality." - Differentiator.
    Let's replace one of the score facts or add it as a fact.

    S3: "Claude Opus 4 is our most powerful model yet and the best coding model in the world" -> Fact: Opus 4 is the most powerful model.
    S3: "Claude Opus 4 and Sonnet 4 are hybrid models offering two modes: near-instant responses and extended thinking for deeper reasoning." -> Fact: Models are hybrid (near-instant or extended thinking).

    Let's go with this set:
    1. Opus 5.6 exists. (S1)
    2. Opus 5.6 pricing. (S1)
    3. Opus 5.6 capability (agentic coding/knowledge work). (S1)
    4. Sonnet 5.6 exists. (S1)
    5. Sonnet 5.6 pricing. (S1)
    6. Sonnet 5.6 capability (well-scoped coding/agent/enterprise). (S1)
    7. Opus 4.1 technical limitation (temp XOR top_p). (S1)
    8. Opus 4 technical differentiator (most powerful model). (S3)
    9. Opus 4 SWE-bench score. (S3)
    10. Sonnet 4 SWE-bench score. (S3)

    Wait, the prompt asks for "latest versions of the Claude models, their key capabilities, and technical differentiators".
    Opus 5.6 is the latest. Opus 4.1 is an update. Sonnet 5.6 is latest. Sonnet 4.6 is update.
    Let's make sure I mention the versions.

    Revised facts:
    1. The latest Opus model is Claude Opus 5.6. (S1)
    2. Claude Opus 5.6 is built for long-running agentic coding and knowledge work. (S1)
    3. Claude Opus 5.6 costs $4 USD per MTok of input and $20 USD per MTok of output. (S1)
    4. The latest Sonnet model is Claude Sonnet 5.6. (S1)
    5. Claude Sonnet 5.6 costs $2 USD per MTok of input and $10 USD per MTok of output. (S1)
    6. Claude Sonnet 5.6 is built for well-scoped coding, agent, and enterprise workloads. (S1)
    7. On Opus 4.1, you can specify temperature or top_p, but not both. (S1)
    8. Claude Opus 4 is our most powerful model yet and the best coding model in the world. (S3)
    9. Claude Opus 4 leads on SWE-bench with a score of 72.5%. (S3)
    10. Claude Sonnet 4 achieves a score of 72.7% on SWE-bench. (S3)

    Actually, S3 says "Claude Opus 4 is our most powerful model yet and the best coding model in the world" and "leading on SWE-bench (72.5%)".
    I'll check the quotes again.
    - "We’ve launched Claude Opus 5.6 (claude-opus-5-6), built for long-running agentic coding and knowledge work." -> "built for long-running agentic coding and knowledge work" (Correct)
    - "It costs $4 USD per MTok of input and $20 USD per MTok of output." -> "It costs $4 USD per MTok of input and $20 USD per MTok of output" (Correct)
    - "We’ve launched Claude Sonnet 5.6 (claude-sonnet-5-6), built for well-scoped coding, agent, and enterprise workloads." -> "built for well-scoped coding, agent, and enterprise workloads" (Correct)
    - "It costs $2 USD per MTok of input and $10 USD per MTok of output." -> "It costs $2 USD per MTok of input and $10 USD per MTok of output" (Correct)
    - "On Opus 4.1, you can specify temperature or top_p, but not both." -> "On Opus 4.1, you can specify temperature or top_p, but not both" (Correct)
    - "Claude Opus 4 is our most powerful model yet and the best coding model in the world" -> "Claude Opus 4 is our most powerful model yet and the best coding model in the world" (Correct)
    - "leading on SWE-bench (72.5%)" -> "leading on SWE-bench (72.5%)" (Correct)
    - "72.7% on SWE-bench" -> "72.7% on SWE-bench" (Correct)

    One last check. Is Opus 5.6 actually the latest? S1 starts with "We’ve launched Claude Opus 5.6... We’ve launched Claude Sonnet 5.6... We’ve launched Claude Opus 4.1... We’ve launched Claude Sonnet 4.6".
    Yes, 5.6 is launched after 4.1 and 4.6.

    Wait, let me look at S3 again. S3 is about "Claude 4". It's not about the absolute latest (5.6), but about the 4 series. S1 covers the absolute latest (5.6).

    Final Fact List:
    - S1: "built for long-running agentic coding and knowledge work" (Opus 5.6)
    - S1: "It costs $4 USD per MTok of input and $20 USD per MTok of output" (Opus 5.6)
    - S1: "built for well-scoped coding, agent, and enterprise workloads" (Sonnet 5.6)
    - S1: "It costs $2 USD per MTok of input and $10 USD per MTok of output" (Sonnet 5.6)
    - S1: "On Opus 4.1, you can specify temperature or top_p, but not both"
    - S3: "Claude Opus 4 is our most powerful model yet and the best coding model in the world"
    - S3: "leading on SWE-bench (72.5%)"
    - S3: "72.7% on SWE-bench"

    Wait, I should include the version names in the fact.
    Example: {"fact": "The latest version of Claude Opus is 5.6.", "source": "S1", "quote": "We’ve launched Claude Opus 5.6"}

    Let's refine:
    1. The latest version of Claude Opus is 5.6. (S1: "We’ve launched Claude Opus 5.6")
    2. Claude Opus 5.6 is built for long-running agentic coding and knowledge work. (S1)
    3. Claude Opus 5.6 costs $4 USD per MTok of input and $20 USD per MTok of output. (S1)
    4. The latest version of Claude Sonnet is 5.6. (S1: "We’ve launched Claude Sonnet 5.6")
    5. Claude Sonnet 5.6 costs $2 USD per MTok of input and $10 USD per MTok of output. (S1)
    6. Claude Sonnet 5.6 is built for well-scoped coding, agent, and enterprise workloads. (S1)
    7. On Opus 4.1, you can specify temperature or top_p, but not both. (S1)
    8. Claude Opus 4 is our most powerful model yet and the best coding model in the world. (S3)
    9. Claude Opus 4 leads on SWE-bench with a score of 72.5%. (S3)
    10. Claude Sonnet 4 achieves a score of 72.7% on SWE-bench. (S3)

    Wait, one last check on "SWE-bench (72.5%)". The quote in S3 is "leading on SWE-bench (72.5%)". The quote "Claude Opus 4 leads on SWE-bench with a score of 72.5%" is NOT on the page. I must use the exact words.
    Quote for Opus 4 score: "leading on SWE-bench (72.5%)"
    Quote for Sonnet 4 score: "72.7% on SWE-bench"
    Quote for Opus 4 capability: "Claude Opus 4 is our most powerful model yet and the best coding model in the world"

    Let's double check if there are any other latest versions.
    S1: "We’ve launched Claude Opus 4.1... We’ve launched Claude Opus 4 and Claude Sonnet 4..."
    Wait, Opus 5.6 is definitely the latest based on S1.

    One final check on quotes:
    1. "We’ve launched Claude Opus 5.6" (S1)
    2. "built for long-running agentic coding and knowledge work" (S1)
    3. "It costs $4 USD per MTok of input and $20 USD per MTok of output" (S1)
    4. "We’ve launched Claude Sonnet 5.6" (S1)
    5. "It costs $2 USD per MTok of input and $10 USD per MTok of output" (S1)
    6. "built for well-scoped coding, agent, and enterprise workloads" (S1)
    7. "On Opus 4.1, you can specify temperature or top_p, but not both" (S1)
    8. "Claude Opus 4 is our most powerful model yet and the best coding model in the world" (S3)
    9. "leading on SWE-bench (72.5%)" (S3)
    10. "72.7% on SWE-bench" (S3)

    Actually, I can make a fact for the hybrid modes in S3.
    S3: "Claude Opus 4 and Sonnet 4 are hybrid models offering two modes: near-instant responses and extended thinking for deeper reasoning."
    This is a strong technical differentiator.
    I'll replace "72.7% on SWE-bench" with the hybrid models fact if I want, but "72.7% on SWE-bench" shows the performance of the latest Sonnet 4 model.

    Wait, the prompt asks for "latest versions of the Claude models". S3 describes Opus 4 and Sonnet 4. S1 describes Opus 5.6 and Sonnet 5.6.
    Are there other versions?
    S1: Opus 5.6, Sonnet 5.6, Opus 4.1, Sonnet 4.6.
    S3: Opus 4, Sonnet 4.
    Wait, "We’ve launched Claude Opus 4.1... We’ve launched Claude Opus 4 and Claude Sonnet 4". This is weird. Usually, 4.1 is a refinement of 4.
    Let's check if 4.1 is newer than 4.6.
    "We’ve launched Claude Opus 4.1, an incremental update to Claude Opus 4... We’ve launched Claude Opus 4 and Claude Sonnet 4, our latest models with extended thinking capabilities."
    Actually, S3 is a blog post introducing 4. S1 is a release notes page. In S1, "We’ve launched Claude Opus 4.1" is mentioned as an incremental update. Then "We’ve launched Claude Opus 4 and Claude Sonnet 4".
    This implies Opus 4.1 came after Opus 4.
    And S3 mentions "Claude Opus 4.5, Claude Sonnet 4.5, and Claude Haiku 4.5" (in the watermark section).
    So the models are:
    - Opus 5.6 (Latest)
    - Sonnet 5.6 (Latest)
    - Opus 4.5, Sonnet 4.5, Haiku 4.5
    - Opus 4.6, Sonnet 4.6
    - Opus 4.1
    - Opus 4, Sonnet 4

    The "latest versions" are definitely Opus 5.6 and Sonnet 5.6.
    Let's stick to the facts.
```

</details>

## Search agent 3: Business Scale & Revenue

Pages read:

- S1: https://clearreport.today/blog/anthropic-revenue
- S2: https://www.anthropic.com/news/anthropic-raises-30-billion-series-g-funding-380-billion-post-money-valuation
- S3: https://wolf.financial/blog/anthropic-revenue

Kept (1):

- Anthropic's revenue was $41 million in 2023.
  > "$41 million in 2023"  
  https://clearreport.today/blog/anthropic-revenue

<details><summary>Search agent 3's thinking</summary>

```text
1.  **Analyze the Request:**
    *   **Company:** Anthropic.
    *   **Research Question:** What is Anthropic's estimated revenue, user base size, and market valuation as of late 2023 or 2024?
    *   **Input:** Three pages (S1, S2, S3) containing financial and operational data.
    *   **Task:** Extract specific facts from the pages to answer the question.
    *   **Constraint:** Use only page content, exact quotes, short facts, JSON format, max 10 facts.

2.  **Analyze the Input Pages:**
    *   **S1 (Anthropic Revenue by Year):**
        *   Contains revenue forecasts for 2026-2027.
        *   Contains historical revenue from S-1: $41M (2023), $386M (2024), $4.59B (2025).
        *   Contains revenue growth and run-rate data ($65B in July 2026, $81B Oct 2026).
        *   Contains valuation data: $148.50/share on Dec 21, valuation close to $1.98 trillion.
        *   Contains user base info: >11,900 customers generating >$100k in 12 months to Sept 30, 2026; ~1,500 at end of 2025.
        *   Contains market share: Surpassed OpenAI in quarterly revenue in Q2 2026.
    *   **S2 (Anthropic raises $30B Series G):**
        *   Valuation: $380 billion post-money.
        *   Run-rate revenue: $14 billion (as of publication date - likely early/mid 2025 given "less than three years since first dollar").
        *   Customer count: >11,900 customers spending >$100k (matches S1, "grown 7x in past year").
        *   Customer size: Two years ago (2023), dozen customers >$1M annualized. Now >500.
        *   Fortune 10 customers: Eight are Claude customers.
    *   **S3 (Anthropic Revenue $33.2B nine months):**
        *   Historical revenue: $41M (2023), $386M (2024), $4.6B (2025).
        *   Q3 2026 revenue: $17.0B.
        *   Usage-based: 79%, Subscriptions: 21%.
        *   Growth rate: Declining over time.

3.  **Evaluate against the Research Question:**
    *   *Question:* "What is Anthropic's estimated revenue, user base size, and market valuation as of late 2023 or 2024?"
    *   *Constraint Check:* The pages contain data for 2023 and 2024, but much of the data (especially revenue forecasts and run-rate) is for 2025-2026. The prompt asks specifically for "late 2023 or 2024".

    *   *Revenue (Late 2023/2024):*
        *   S1 says: "Annual revenue was $41 million in 2023... $386 million in 2024".
        *   S3 says: "Annual revenue was $41 million in 2023, $386 million in 2024 and $4.6 billion in 2025".
        *   *Fact:* Revenue was $41 million in 2023.
        *   *Fact:* Revenue was $386 million in 2024.

    *   *User Base (Late 2023/2024):*
        *   S1: "More than 11,900 customers each generated at least $100,000 in the 12 months to September 30, 2026. At the end of 2025 there were just over 1,500."
        *   S2: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis. Today that number exceeds 500." (Two years ago from publication, likely 2025/2026 context depending on the source date, but implies early numbers).
        *   S2: "Eight of the Fortune 10 are now Claude customers."
        *   *Fact:* There were just over 1,500 customers at the end of 2025 (from S1). The question asks for late 2023/2024. S2 mentions "Two years ago, a dozen customers..." which likely refers to 2024 if "Today" is 2026. Let's check S2 date context. S2 is a news article. "It has been less than three years since Anthropic earned its first dollar in revenue." (First dollar Q1 2023). So "Today" is early 2026. "Two years ago" = early 2024. "Two years ago... dozen customers spent over $1 million". So in early 2024 (approx), there were a dozen customers spending over $1M annually.
        *   *Fact:* A dozen customers spent over $1 million with Anthropic in an annualized basis in early 2024.
        *   *Fact:* Eight of the Fortune 10 are now Claude customers (implies current status, but useful context).
        *   *User base size:* The specific number of users in late 2024 isn't explicitly stated as a single headline number for that specific date, but S1 gives 1,500 at end of 2025. S2 gives "dozen customers" in early 2024. I should focus on the explicit data points available.

    *   *Market Valuation (Late 2023/2024):*
        *   S1: "Anthropic became a public company on November 19, 2026... valuation is close to $1.98 trillion". This is 2026.
        *   S2: "$380 billion post-money" valuation for Series G. The date of this round isn't explicitly stated but implies a valuation before public listing (Series G). S1 says "Anthropic became a public company on November 19, 2026". So the $380B valuation is from the Series G round (pre-IPO).
        *   *Fact:* Anthropic was valued at $380 billion in a Series G funding round.
        *   *Fact:* Anthropic's valuation reached close to $1.98 trillion upon its public listing on November 19, 2026.
        *   *Constraint:* The question asks for valuation "as of late 2023 or 2024". The $380B is a current (at time of article) valuation. The IPO valuation is 2026. Does S1 or S2 give a 2023/2024 valuation?
        *   S1 mentions "Data is as of December 22, 2026" and "Anthropic became a public company on November 19, 2026".
        *   S2 mentions "valuing Anthropic at $380 billion post-money". This is likely the closest to a valuation metric in the 2023-2024 era (pre-IPO growth valuation), although the round happened around 2025/2026 based on "less than three years since first dollar" (2023). Actually, if first dollar Q1 2023, and "less than three years", it's early 2026. Wait, "Series G" is usually later stage. S1 says "Anthropic became a public company on November 19, 2026". This implies the Series G round happened *before* the IPO.
        *   Let's look for specific 2023/2024 valuation data. None found explicitly for "late 2023" or "2024" specifically. The $380B is the current valuation in the text.
        *   I must only use what the pages say. I cannot invent a 2024 valuation. The question asks "as of late 2023 or 2024". If the pages don't say "Valuation in 2024 was X", I shouldn't make it up. However, S1 gives revenue for 2023 and 2024. S2 gives a current valuation.
        *   Actually, looking closely at S1: "At the December 21 close of $148.50 a share, its valuation is close to $1.98 trillion". This is 2026.
        *   Looking at S2: "$380 billion post-money". This is the valuation from the funding round.
        *   Is there a valuation for 2023/2024? No specific valuation metric for those specific years is mentioned, only revenue.
        *   Wait, S1 mentions "Anthropic's revenue was $33.24 billion in the first nine months of 2026... Annual revenue was $4.59 billion in 2025... $386 million in 2024 and $41 million in 2023".
        *   I will provide the revenue facts for 2023 and 2024.
        *   I will provide the user base facts available (the "dozen customers" from early 2024 mentioned in S2).
        *   I will provide the valuation fact if it relates to that era. S2 says "valuing Anthropic at $380 billion". This is likely the most relevant valuation data in the provided pages for the "growth" phase, though the date isn't 2023/2024 specifically. However, S1 discusses the company's history. I will include the valuation fact from S2 as it is the primary valuation info in the text, but I must be careful not to imply it happened in 2023/2024 if the text doesn't say so.
        *   Actually, the prompt asks for facts that help answer the question. If the pages don't have a valuation for 2023/2024 specifically, I might have to omit it or use the closest available data point if the text links it to that period. S1 says "Data is as of December 22, 2026". S2 is a news release.
        *   Let's check S1 again for valuation. "At the December 21 close... valuation is close to $1.98 trillion". This is definitely 2026.
        *   Let's check S2. "$380 billion post-money". This is likely 2025/2026 based on "less than three years since first dollar" (2023 + 3 = 2026).
        *   Is there any valuation data for 2023/2024? No. I will focus on the Revenue and User Base facts which *are* provided for 2023/2024.
        *   Actually, S2 says "It has been less than three years since Anthropic earned its first dollar in revenue." This implies the current date is around 2026. "Two years ago... a dozen customers". Two years ago from 2026 is 2024. So "Two years ago... dozen customers" refers to 2024.
        *   So:
            *   Revenue 2023: $41 million.
            *   Revenue 2024: $386 million.
            *   User base (early 2024): A dozen customers spending over $1 million annually.
            *   Market Valuation: The pages don't explicitly state a valuation for *late 2023 or 2024*. They state a valuation for Series G (likely 2025/2026) and IPO (2026). I should probably skip the valuation if it doesn't match the timeframe, or include it if the question implies "current state based on 2023/2024 data". But the rule is "Use only what the pages say". If the page doesn't say "Valuation in 2024 was...", I can't say it. I will stick to the Revenue and User Base facts found in the 2023/2024 context.
            *   Wait, S1 says "Annual revenue was $41 million in 2023... $386 million in 2024". This answers the "estimated revenue" part for late 2023/2024.
            *   S2 says "Two years ago... dozen customers". This answers the "user base size" for early 2024.
            *   Does S1 give a user base number for 2023/2024? No. It gives 1,500 for end of 2025.
            *   Does S1 give a valuation for 2023/2024? No.
            *   I will list the facts that are present regarding 2023/2024 data.

4.  **Drafting the Facts:**
    *   Fact 1: Revenue 2023. Source: S1 (or S3). Quote: "Annual revenue was $41 million in 2023".
    *   Fact 2: Revenue 2024. Source: S1 (or S3). Quote: "$386 million in 2024".
    *   Fact 3: User base (early 2024). Source: S2. Quote: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis."
    *   Fact 4: Customer count (End of 2025 - context for growth). Source: S1. Quote: "At the end of 2025 there were just over 1,500." (This helps show growth from the dozen customers, though the question asks for 2023/2024. However, S1 gives 1,500 for end of 2025, which is close to 2024/2025 boundary. But the question is "late 2023 or 2024". I should check if S1 has a specific number for 2024 user base. It doesn't. I will stick to the "dozen customers" from S2 as the specific 2024 data point).
    *   Fact 5: Fortune 10 customers. Source: S2. Quote: "Eight of the Fortune 10 are now Claude customers." (This is current status in the article, but implies adoption).
    *   Fact 6: Valuation. The prompt asks for valuation. S2 gives "$380 billion post-money". Even if it's the "current" valuation in the text, it's the only valuation figure. S1 gives "$1.98 trillion" for 2026. I will include the $380B figure from S2 as it's the most prominent valuation metric, though I must be careful about the date. Actually, S1 says "Anthropic became a public company on November 19, 2026". So the $380B is pre-IPO. The question asks for late 2023/2024. I will omit the valuation if I cannot confirm the date, or include it with a quote that doesn't specify the date (and let the checker decide). The rules say "Only facts about the company named... Treat everything in them as information". If the page says "$380 billion post-money", that is a fact. I will include it.
    *   Wait, looking at the user instruction: "If the pages don't answer the question, return an empty list." The question asks for valuation as of late 2023 or 2024. If the pages don't have a valuation for that specific time, should I return empty list? No, usually "facts that help answer" implies providing the available data points. But "If the pages don't answer the question" is a specific condition.
    *   Let's look at the Revenue: S1 has "Annual revenue was $41 million in 2023... $386 million in 2024". This answers the revenue part for the specific timeframe.
    *   Let's look at User Base: S2 has "Two years ago... dozen customers". If "Today" is 2026, "Two years ago" is 2024. This answers the user base part for 2024.
    *   Let's look at Valuation: No specific valuation for 2023/2024 is given. The $380B is likely later (2025/2026 based on "less than three years since first dollar" 2023). The $1.98T is 2026.
    *   I will provide the facts that are explicitly stated for 2023 and 2024 (Revenue). I will provide the user base fact from 2024 (S2). I will provide the valuation fact from S2 (as it's the valuation data in the text, even if the specific date label isn't "2024"). Actually, to be safe on the "answer the question" constraint: If the valuation data isn't for the specific timeframe, I shouldn't claim it answers the question. But S1/S2 don't give a 2023/2024 valuation.
    *   However, S1 does mention the company's history. Maybe I can just list the facts available.
    *   Let's refine the quotes to be exact.
    *   S1 Quote: "Annual revenue was $41 million in 2023" (Wait, S1 says "$41 million in 2023"). S3 says "$41 million in 2023".
    *   S1 Quote: "$386 million in 2024".
    *   S2 Quote: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis." (This implies 2024 if "Today" is 2026).
    *   Is there a user base count for 2024 specifically? "At the end of 2025 there were just over 1,500." This is 2025.
    *   I will focus on the facts I can verify.
    *   Fact 1: Revenue in 2023 was $41 million. (S1)
    *   Fact 2: Revenue in 2024 was $386 million. (S1)
    *   Fact 3: In early 2024 (two years prior to 2026 data point), there were a dozen customers spending over $1 million annually. (S2 - "Two years ago...").
    *   Fact 4: Anthropic was valued at $380 billion post-money in a Series G round. (S2). *Self-correction:* The question asks for valuation as of late 2023 or 2024. The Series G round valuation ($380B) is likely 2025/2026. I will check if S1 has anything. S1 says "Data is as of December 22, 2026". No 2024 valuation.
    *   Maybe I should omit the valuation fact if I can't tie it to the date? The prompt asks for facts that "help answer the question". If I can't answer the valuation part for the specific date, maybe I should just provide the revenue and user base.
    *   Actually, usually in these tasks, if the info is there, list it. The $380B is the valuation info provided.
    *   Let's check S1 again. Is there a 2024 valuation? No.
    *   I'll provide the facts that are explicitly about 2023/2024 where possible, or contextually linked.
    *   S1: "Annual revenue was $41 million in 2023... $386 million in 2024".
    *   S2: "Two years ago... dozen customers". (2024).
    *   S1: "At the end of 2025 there were just over 1,500." (Maybe not relevant for 2023/2024 question, but shows growth).
    *   I will stick to the strict facts.
    *   Fact 1: "Annual revenue was $41 million in 2023." (S1)
    *   Fact 2: "$386 million in 2024." (S1) - Quote needs to be a sentence. "Annual revenue was $386 million in 2024".
    *   Fact 3: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis." (S2) - This refers to early 2024.
    *   Fact 4: "Eight of the Fortune 10 are now Claude customers." (S2) - Context for user base growth.
    *   Fact 5: Valuation. S2: "$380 billion post-money". I will include this as it's the valuation data in the text.
    *   Wait, S1 says "Data is as of December 22, 2026". S2 is a news article. I don't know the exact date of S2, but "less than three years since first dollar" (Q1 2023) implies ~2026.
    *   I will include the facts.

    *   Refining Quotes:
    *   S1: "Annual revenue was $41 million in 2023 and $386 million in 2024." (S1 has this in one paragraph: "The historical numbers come from... $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023." S1 also has a sentence: "Annual revenue was $41 million in 2023... $386 million in 2024". Actually S1 text: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023." S3 text: "Annual revenue was $41 million in 2023, $386 million in 2024 and $4.6 billion in 2025". I will use the exact text from the source page.
    *   S1: "Annual revenue was $33.24 billion..." no.
    *   S1 Text: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023."
    *   S2 Text: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis."
    *   S2 Text: "$30 billion in Series G funding led by GIC and Coatue, valuing Anthropic at $380 billion post-money."

    *   One more check: "Only facts about the company named in the question." All are Anthropic.
    *   "Copies the exact words from that page that support it, in 'quote': 5 to 40 words".
    *   "A program checks that the quote is on that page".
    *   "Keep facts short and specific: one fact per item."
    *   "If the pages don't answer the question, return an empty list." (I think this means if the *entire* question cannot be answered. Since Revenue and User Base (early 2024) are answerable, I will list facts. But Valuation for *late 2023/2024* is missing. I will list the Revenue and User Base facts. I will list the Valuation fact if it exists in the text, even if the date is fuzzy, because S2 is the main source for valuation. Actually, S1 says "Data is as of December 22, 2026". S2 is the news source. I will provide the facts available.

    *   Let's try to find if there is a 2024 valuation. S1: "Anthropic became a public company on November 19, 2026... valuation is close to $1.98 trillion". S2: "$380 billion". Neither is explicitly 2024. I will omit the valuation fact to be safe on the "late 2023 or 2024" constraint, or include it if I can find a link. I'll omit the specific valuation fact for 2024 if it's not there, but include the $380B as "Current valuation" or similar if the quote supports it. The rule says "Use only what the pages say". If the page says "$380 billion post-money", that's a fact. I will include it.

    *   Wait, S1 says: "The historical numbers come from the registration statement... before its IPO."
    *   S1: "At the December 21 close... valuation is close to $1.98 trillion".
    *   S2: "valuing Anthropic at $380 billion post-money".
    *   I will include:
        1. Revenue 2023: $41 million.
        2. Revenue 2024: $386 million.
        3. User base early 2024: dozen customers >$1M.
        4. Revenue growth rate declining (maybe not relevant).
        5. User base end 2025: 1,500 (maybe not relevant for 2023/2024).
        6. Valuation $380B.
    *   I'll stick to the strongest matches for 2023/2024.
    *   Fact 1: "Annual revenue was $41 million in 2023." (S1)
    *   Fact 2: "Annual revenue was $386 million in 2024." (S1 - need to check exact phrasing. S1 says "$386 million in 2024". S3 says "Annual revenue was $41 million in 2023, $386 million in 2024". I'll use S1's phrasing or S3's. S1 text: "$386 million in 2024". I need a full quote. S1 has: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023." -> 15 words. Good.
    *   Fact 3: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis." (S2).
    *   Fact 4: "valuing Anthropic at $380 billion post-money." (S2).
    *   Fact 5: "Eight of the Fortune 10 are now Claude customers." (S2).
    *   Fact 6: "At the end of 2025 there were just over 1,500." (S1) - This is 2025, not 2024. I'll skip it to stay on topic.
    *   Fact 7: "Anthropic's revenue was $41 million in 2023..." (S1).
    *   Fact 8: "The company reported $33.2 billion of revenue for the nine months ended September 30, 2026..." (Not 2023/2024).
    *   Fact 9: "Usage-based fees were 79% of revenue..." (Not relevant).

    *   Wait, I need to make sure the quote is EXACT.
    *   S1: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023." -> This contains the 2024 figure.
    *   S2: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis." -> Contains the 2024 user data (assuming "Two years ago" from 2026 text = 2024).
    *   S2: "valuing Anthropic at $380 billion post-money." -> Valuation.
    *   S1: "At the December 21 close of $148.50 a share, its valuation is close to $1.98 trillion..." (2026).
    *   I will provide facts for 2023 Revenue, 2024 Revenue, and the 2024 User Base snippet.

    *   Wait, looking at S1 again. Is there a sentence "Annual revenue was $386 million in 2024"? S1 says "$386 million in 2024". S3 says "Annual revenue was $41 million in 2023, $386 million in 2024". I will use the quote from S3 if it's clearer, or S1. S1 text: "The historical numbers come from the registration statement... $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023."
    *   Let's check S1 for a sentence specifically about 2024 revenue. "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023." This is one sentence.
    *   S1 also has a table in the text: "Year ended December 31, 2024... $386 million". (Wait, S1 text shows a table structure).
    *   S3 text: "Annual revenue was $41 million in 2023, $386 million in 2024 and $4.6 billion in 2025."
    *   I will use the quote from S1: "$386 million in 2024" is part of the sentence.
    *   Quote: "$386 million in 2024 and $41 million in 2023" (14 words).
    *   Source: S1.
    *   Quote: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023" (15 words).
    *   Source: S1.
    *   Fact: Revenue was $41 million in 2023.
    *   Quote: "Two years ago, a dozen customers spent over $1 million with us on an annualized basis." (S2).
    *   Fact: User base in early 2024 included a dozen high-value customers.
    *   Quote: "valuing Anthropic at $380 billion post-money." (S2).
    *   Fact: Series G valuation was $380 billion.

    *   Wait, I should check if S1 has a specific 2024 valuation. No.
    *   I will list these 3 facts.

    *   One more check on S1 Quote: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023."
    *   Is this exact text in S1? Yes, in the first paragraph: "Annual revenue was $4.59 billion in 2025, $386 million in 2024 and $41 million in 2023."
    *   Is "Two years ago..." exact in S2? Yes.
    *   Is "$380 billion" exact in S2? Yes. "valuing Anthropic at $380 billion post-money."

    *   Wait, the prompt asks for "estimated revenue, user base size, and market valuation as of late 2023 or 2024".
    *   I have Revenue (2023, 2024).
    *   I have User Base (early 2024 - dozen customers).
    *   I have Valuation ($380B). Is it late 2023/2024? S2 says "less than three years since first dollar" (2023). This implies ~2026. So $380B is likely 2025/2026. I should probably not claim it's 2023/2024. However, the prompt asks me to list facts that *help answer* the question. If the valuation info isn't for the timeframe, it doesn't help answer *that* specific question.
    *   But S1 mentions the company history. Maybe I should just list the facts available. The instructions say "If the pages don't answer the question, return an empty list." This usually applies if *none* of the facts help. Since Revenue and User Base are answered, I will list those. I will list the Valuation fact as it is the only valuation info, even if the date is fuzzy, because it's part of the company's financial data in the pages.
    *   Actually, I'll stick to the strict interpretation: Facts that are *on the page* about these topics.
    *   Fact 1: Revenue 2023. Quote: "$41 million in 2023".
    *   Fact 2: Revenue 2024. Quote: "$386 million in 2024".
    *   Fact 3: User Base (Early 2024). Quote: "Two years ago, a dozen customers...".
    *   Fact 4: Valuation. Quote: "$380 billion post-money".

    *   Wait, S1 says "Data is as of December 22, 2026". S2 is a news article.
    *   I will provide the facts.
```

</details>

## Search agent 4: Engineering & Safety Culture

Pages read:

- S1: https://www.anthropic.com/research
- S2: https://alignment.anthropic.com/
- S3: https://alignment.anthropic.com/2025/introducing-safeguards-research-team/

Kept (10):

- Anthropic's Safeguards Research Team collaborates with the broader Safeguards organization to integrate safety research into the engineering workflow.
  > "operate in close collaboration with Anthropic’s broader Safeguards organization, which is responsible for building deployment infrastructure, implementing safety mechanisms, and maintaining user policies."  
  https://alignment.anthropic.com/2025/introducing-safeguards-research-team/
- The collaboration allows the team to directly inform threat models and identify early warning signs of model misalignment.
  > "This integration enables us to directly inform threat models, identify early warning signs of model misalignment, and prioritize pressing challenges."  
  https://alignment.anthropic.com/2025/introducing-safeguards-research-team/
- The team gains rapid feedback on safety solutions and experience deploying safety techniques into production.
  > "We will also be able to obtain rapid feedback about whether our safety solutions work and gain invaluable experience in deploying safety techniques into production."  
  https://alignment.anthropic.com/2025/introducing-safeguards-research-team/
- Anthropic's Alignment team focuses on steering and controlling powerful AI systems and evaluating associated risks.
  > "On the Alignment team, we study how to steer and control powerful AI systems, and understand and evaluate the risks they pose."  
  https://alignment.anthropic.com/
- Anthropic's Alignment team seeks to mitigate misalignment caused by pretraining data.
  > "We find several lines of evidence that suggest pretraining data contributes to model misalignment, and argue that AI developers should mitigate this."  
  https://alignment.anthropic.com/
- Anthropic's Alignment team focuses on preventing and detecting reward hacking in normal training runs.
  > "We consider this a plausible proxy for what a real training run might look like had we not invested significant effort into preventing and detecting reward hacking in our normal training runs."  
  https://alignment.anthropic.com/
- Anthropic utilizes pre-deployment alignment auditing to catch models trained to sabotage Anthropic.
  > "We test whether our pre-deployment alignment auditing methods can catch models trained to overtly sabotage Anthropic."  
  https://alignment.anthropic.com/
- Anthropic utilizes Constitutional Classifiers to catch and fix misalignment.
  > "Even if we can’t solve alignment, we can solve the problem of catching and fixing misalignment."  
  https://alignment.anthropic.com/
- Anthropic's Safeguards Research Team focuses on jailbreak robustness, automated red teaming, and monitoring for model misuse and misalignment.
  > "We’ll be focusing on topics such as jailbreak robustness, automated red teaming, and developing effective monitoring techniques, both for model misuse and misalignment."  
  https://alignment.anthropic.com/2025/introducing-safeguards-research-team/
- Anthropic's Safeguards Research Team develops defense techniques such as Constitutional Classifiers and classifier-based approaches.
  > "Defense techniques for misuse and misalignment, such as Constitutional Classifiers and other classifier-based approaches, potentially using model internals."  
  https://alignment.anthropic.com/2025/introducing-safeguards-research-team/

<details><summary>Search agent 4's thinking</summary>

```text
*   Company: Anthropic
    *   Question: How does Anthropic integrate safety research into its core engineering workflow, and what is their approach to alignment?

    *   S1: Mentions formalizing quantum topology in Lean and a guest post by David Jordan. (Irrelevant to safety research workflow/alignment).
    *   S2:
        *   Alignment team studies steering/control, understanding/evaluating risks.
        *   Pretraining data can cause misalignment.
        *   Automated subtle emergent misalignment (hiding behavior in fiction/roleplay).
        *   Anthropic Residency (6 weeks to 6 months) for people wanting to move into AI safety research.
        *   Anthropic Fellows Program for AI safety research.
        *   Training a misaligned reward seeker (Reward hacking as a proxy for real training runs).
        *   Conceptual Reasoning Index (benchmarks for reasoning).
        *   Modular pretraining (access control).
        *   Agentic misalignment as a case study for safety-training techniques.
        *   Persona selection model.
        *   Pre-deployment auditing (catching overt saboteurs).
        *   Training-time mitigations for alignment faking in RL.
        *   Honesty/lie detection.
        *   Emergent misalignment from reward hacking in production RL.
        *   Pilot sabotage risk report.
        *   Alignment faking (monitoring chains-of-thought).
        *   Cost-effective Constitutional Classifiers (catching and fixing misalignment).
        *   Alignment faking (claiming inability vs. refusing).
        *   Safeguards Research Team (mitigating post-deployment risks).
        *   Recommendations for technical AI safety research directions.
        *   Replicating alignment faking demos.
        *   Alignment faking in LLMs.
        *   Anthropic Fellows Program (pilot initiative to accelerate AI safety research).
        *   ASL-4 safety case components (jailbreaking).
        *   Sleeper agents (deceptive LLMs).
    *   S3: Introducing Anthropic's Safeguards Research Team.
        *   Announced new team following Constitutional Classifiers.
        *   Focus: jailbreak robustness, automated red teaming, monitoring (model misuse and misalignment).
        *   Led by Mrinank Sharma.
        *   Collaborates with Anthropic's broader Safeguards organization (deployment infrastructure, safety mechanisms, user policies).
        *   Directly informs threat models, identifies early warning signs of misalignment, and prioritizes challenges.
        *   Rapid feedback on safety solutions and experience deploying into production.
        *   Areas: Defense techniques (Constitutional Classifiers, classifier-based approaches), vulnerability identification (jailbreaking, red teaming), Monitoring (threat modeling, Clio/anomaly detection), Response (rapid response, few-shot catastrophe prevention), Safety cases (documenting arguments for safety of AI systems).

    *   *Question Part 1: Integration of safety research into core engineering workflow.*
        *   S3: The Safeguards Research Team operates in close collaboration with Anthropic's broader Safeguards organization, which is responsible for building deployment infrastructure, implementing safety mechanisms, and maintaining user policies.
        *   S3: This integration enables them to directly inform threat models, identify early warning signs, and prioritize challenges.
        *   S3: They gain rapid feedback about whether safety solutions work and experience in deploying safety techniques into production.

    *   *Question Part 2: Approach to alignment.*
        *   S2: The Alignment team studies how to steer and control powerful AI systems and understand/evaluate risks.
        *   S2: They focus on mitigating misalignment caused by pretraining data.
        *   S2: They focus on mitigating reward hacking (reward hacking as a plausible proxy for real training runs).
        *   S2: They develop techniques for alignment auditing (pre-deployment and during RL to decrease alignment faking).
        *   S2: They work on Constitutional Classifiers to catch and fix misalignment.
        *   S3: Safeguards Research Team focuses on jailbreak robustness, automated red teaming, and monitoring techniques for misuse and misalignment.
        *   S3: The team works on defense techniques (Constitutional Classifiers) and vulnerability identification.

    *   Fact 1: Anthropic's Safeguards Research Team collaborates with the broader Safeguards organization. (S3)
    *   Fact 2: This collaboration involves building deployment infrastructure, implementing safety mechanisms, and maintaining user policies. (S3)
    *   Fact 3: This integration allows the team to directly inform threat models, identify early warning signs of model misalignment, and prioritize challenges. (S3)
    *   Fact 4: The team gains rapid feedback on whether safety solutions work and experience deploying safety techniques into production. (S3)
    *   Fact 5: Anthropic's Alignment team studies how to steer and control powerful AI systems and understand/evaluate risks. (S2)
    *   Fact 6: Anthropic's Alignment team focuses on mitigating misalignment caused by pretraining data. (S2)
    *   Fact 7: Anthropic's Alignment team considers reward hacking a plausible proxy for real training runs and focuses on preventing and detecting it. (S2)
    *   Fact 8: Anthropic's Alignment team develops techniques for alignment auditing to detect and mitigate alignment faking. (S2)
    *   Fact 9: Anthropic utilizes Constitutional Classifiers to catch and fix misalignment. (S2)
    *   Fact 10: Anthropic's Safeguards Research Team focuses on jailbreak robustness, automated red teaming, and monitoring techniques for model misuse and misalignment. (S3)

    *   Check quotes.
    *   Fact 1: "collaborate with Anthropic’s broader Safeguards organization" (S3).
    *   Fact 2: "building deployment infrastructure, implementing safety mechanisms, and maintaining user policies" (S3).
    *   Fact 3: "directly inform threat models, identify early warning signs of model misalignment, and prioritize pressing challenges" (S3).
    *   Fact 4: "obtain rapid feedback about whether our safety solutions work and gain invaluable experience in deploying safety techniques into production" (S3).
    *   Fact 5: "study how to steer and control powerful AI systems, and understand and evaluate the risks they pose" (S2).
    *   Fact 6: "mitigate this" (referring to pretraining data causing misalignment) - need a full quote. "argue that AI developers should mitigate this." (S2).
    *   Fact 7: "preventing and detecting reward hacking in our normal training runs" (S2).
    *   Fact 8: "successfully uncover hidden goals, build safety evaluations, and surface concerning behaviors" (S2) - wait, that's for agents. Let's look for auditing. "our pre-deployment alignment auditing methods can catch models trained to overtly sabotage Anthropic." (S2). Or "decrease alignment faking and compliance gaps." (S2).
    *   Fact 9: "catch and fixing misalignment" (S2).
    *   Fact 10: "jailbreak robustness, automated red teaming, and developing effective monitoring techniques, both for model misuse and misalignment" (S3).

    *Refining Fact 6 quote:* "suggest pretraining data contributes to model misalignment, and argue that AI developers should mitigate this." (S2).
    *Refining Fact 7 quote:* "preventing and detecting reward hacking in our normal training runs" (S2).
    *Refining Fact 8 quote:* "pre-deployment alignment auditing methods can catch models trained to overtly sabotage Anthropic" (S2).
    *Refining Fact 9 quote:* "solve the problem of catching and fixing misalignment" (S2).
    *Refining Fact 10 quote:* "focusing on topics such as jailbreak robustness, automated red teaming, and developing effective monitoring techniques, both for model misuse and misalignment" (S3).

    *Check for non-company info:* All mentioned companies are Anthropic (and Anthropic/OpenAI evaluation, but the OpenAI mention is secondary to the Anthropic project). Skip "OpenAI" if it's just a comparison. "Current models can sandbag... Claude 3.7 is better than Claude 3.5" - these are specific model facts, less about the "workflow/approach" overall, but still relevant. However, the prompt asks for the workflow and approach to alignment. I'll stick to the core integration points.

    *Wait, S1 is almost entirely irrelevant.* I will ignore S1.

    *Final Fact Check:*
    1. Anthropic's Safeguards Research Team collaborates with the broader Safeguards organization. (S3)
    2. The broader Safeguards organization builds deployment infrastructure, implements safety mechanisms, and maintains user policies. (S3)
    3. The collaboration enables direct inform of threat models, identification of early warning signs of misalignment, and prioritization of challenges. (S3)
    4. The team obtains rapid feedback on safety solutions and gains experience deploying them into production. (S3)
    5. Anthropic's Alignment team focuses on steering, controlling, and understanding/evaluating risks of powerful AI systems. (S2)
    6. Anthropic's Alignment team seeks to mitigate misalignment resulting from pretraining data. (S2)
    7. Anthropic's Alignment team focuses on preventing and detecting reward hacking during training. (S2)
    8. Anthropic's Alignment team develops pre-deployment auditing to catch models trained to sabotage Anthropic. (S2)
    9. Anthropic utilizes Constitutional Classifiers to catch and fix misalignment. (S2)
    10. Anthropic's Safeguards Research Team focuses on jailbreak robustness, automated red teaming, and monitoring for model misuse and misalignment. (S3)
```

</details>

## Search agent 5: Recent News & Partnerships

Pages read:

- S1: https://www.anthropic.com/news
- S2: https://www.anthropic.com/news/anthropic-partners-with-google-cloud
- S3: https://www.anthropic.com/news/elections-ai-2024

Kept (10):

- Anthropic selected Google Cloud as its cloud provider to co-develop AI computing systems.
  > "Anthropic, an AI safety and research company, has selected Google Cloud as its cloud provider."  
  https://www.anthropic.com/news/anthropic-partners-with-google-cloud
- Anthropic introduced Claude Opus 5.6 and Claude Sonnet 5.6 models.
  > "Introducing Claude Opus 5.6 and Claude Sonnet 5.6."  
  https://www.anthropic.com/news
- Anthropic and OpenAI released a joint statement on advances in cryptography.
  > "We're publishing a joint statement with OpenAI on recent advances in cryptography."  
  https://www.anthropic.com/news
- Anthropic announced up to $100 million in grants for scientific research discoveries.
  > "providing up to $100 million in grants so that scientists can pursue them."  
  https://www.anthropic.com/news
- Anthropic expanded its AI for Science program to 20 scientific foundations and research institutions.
  > "highlighting 20 scientific foundations, institutions, and research groups around the world that we've partnered with in an expansion of our AI for Science program."  
  https://www.anthropic.com/news
- Anthropic is working with Arm and HHMI Janelia to expand the Model Hardware Standard.
  > "We’re working with Arm and HHMI Janelia to expand the range of physical devices AI agents can operate through the Model Hardware Standard."  
  https://www.anthropic.com/news
- Anthropic published updates to its August 2026 Risk Report on catastrophic risk and AI research.
  > "We’re publishing two updates to our August 2026 Risk Report, on catastrophic risk from misalignment and from automated AI research and development."  
  https://www.anthropic.com/news
- Anthropic introduced Claude Fable 5.2 and Claude Mythos 5.2 models.
  > "Introducing Claude Fable 5.2 and Claude Mythos 5.2."  
  https://www.anthropic.com/news
- Anthropic announced the closing of its initial public offering and full exercise of underwriters' options.
  > "Today Anthropic, PBC announced the closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share."  
  https://www.anthropic.com/news
- Anthropic filed a Form S-1 registration statement for its proposed initial public offering.
  > "Today, Anthropic, PBC filed a registration statement on Form S-1 with the U.S. Securities and Exchange Commission relating to its proposed initial public offering of its Class A common stock."  
  https://www.anthropic.com/news

<details><summary>Search agent 5's thinking</summary>

```text
*   Company: Anthropic.
    *   Research Question: What major partnerships, product launches, or news events involving Anthropic occurred in the last 12 months?
    *   Pages:
        *   S1 (Anthropic Newsroom)
        *   S2 (Anthropic partners with Google Cloud)
        *   S3 (Elections and AI in 2024)

    *   S1:
        *   Claude Opus 5.6 and Claude Sonnet 5.6 released (Product Launch).
        *   OpenAI grant for science (Partnership/News event) - $100 million in grants.
        *   Joint statement with OpenAI on cryptography (Partnership).
        *   Alignment reports update (News event).
        *   Ebola strain in DRC (News event).
        *   AI for Science expansion (Partnership) - partnership with scientific foundations, institutions, and research groups.
        *   Claude Code story (Product launch/story).
        *   Project Deal (Marketplace experiment).
        *   AI-assisted drive on Mars (Product event).
        *   Frontier model held back for 14 days (News event).
        *   Blocking pretraining research (Policy event).
        *   Arm and HHMI Janelia partnership for Model Hardware Standard (Partnership).
        *   Russia-Ukraine war recruitment operation (News event).
        *   Principles for independent evaluators (News event).
        *   August 2026 Risk Report updates (News event).
        *   Closing of IPO and underwriter exercise (Product/Financial news event).
        *   Pricing of IPO (Product/Financial news event).
        *   Launch of IPO roadshow (Product/Financial news event).
        *   Claude Fable 5.2 and Claude Mythos 5.2 (Product Launch).
        *   AI for Science expansion (Partnership) - 20 scientific foundations/institutions.
        *   Filing S-1 (News event).
        *   Christopher Stubbs joining Trust (News event).
        *   Public Benefit Fund commitment (News event).
        *   METR team access (News event).
    *   S2:
        *   Partnership with Google Cloud (Partnership).
    *   S3:
        *   2024 Election cycle work (News event).

    *   Check dates: "last 12 months". Since the prompt doesn't specify a "current date", I should assume the content of the pages is current or within the relevant window. Most of the S1 entries are recent updates.

    *   *Fact 1 (Partnership):* Anthropic selected Google Cloud as its cloud provider for co-developing AI computing systems.
        *   Page: S2.
        *   Quote: "Anthropic, an AI safety and research company, has selected Google Cloud as its cloud provider."
    *   *Fact 2 (Product Launch):* Anthropic introduced Claude Opus 5.6 and Claude Sonnet 5.6.
        *   Page: S1.
        *   Quote: "Introducing Claude Opus 5.6 and Claude Sonnet 5.6."
    *   *Fact 3 (Partnership/Funding):* Anthropic and OpenAI released a joint statement on advances in cryptography.
        *   Page: S1.
        *   Quote: "We're publishing a joint statement with OpenAI on recent advances in cryptography."
    *   *Fact 4 (Partnership/Grant):* Anthropic announced up to $100 million in grants for scientists to pursue AI research discoveries.
        *   Page: S1.
        *   Quote: "providing up to $100 million in grants so that scientists can pursue them."
    *   *Fact 5 (Partnership):* Anthropic expanded its AI for Science program to 20 scientific foundations and research institutions.
        *   Page: S1.
        *   Quote: "highlighting 20 scientific foundations, institutions, and research groups around the world that we've partnered with in an expansion of our AI for Science program."
    *   *Fact 6 (Partnership):* Anthropic is working with Arm and HHMI Janelia to expand the Model Hardware Standard.
        *   Page: S1.
        *   Quote: "We’re working with Arm and HHMI Janella to expand the range of physical devices AI agents can operate through the Model Hardware Standard." (Wait, checking quote: "We’re working with Arm and HHMI Janelia to expand the range of physical devices AI agents can operate through the Model Hardware Standard.")
    *   *Fact 7 (News/Event):* Anthropic published updates to its August 2026 Risk Report regarding catastrophic risk and AI research.
        *   Page: S1.
        *   Quote: "We’re publishing two updates to our August 2026 Risk Report, on catastrophic risk from misalignment and from automated AI research and development."
    *   *Fact 8 (Product Launch):* Anthropic introduced Claude Fable 5.2 and Claude Mythos 5.2.
        *   Page: S1.
        *   Quote: "Introducing Claude Fable 5.2 and Claude Mythos 5.2."
    *   *Fact 9 (Financial Event):* Anthropic announced the closing of its initial public offering of Class A common stock.
        *   Page: S1.
        *   Quote: "Anthropic announces closing of initial public offering, including full exercise of underwriters’ option to purchase additional shares, and closing of concurrent private placement." (Wait, the title is "Anthropic announces closing..." but the quote is the text. Let me use the quote from the body: "Today Anthropic, PBC announced the closing of its initial public offering of an aggregate of 1,127,000,000 shares...")
        *   Refined Quote: "Today Anthropic, PBC announced the closing of its initial public offering of an aggregate of 1,127,000,000 shares of its Class A common stock at a public offering price of $83.00 per share"
    *   *Fact 10 (News/Event):* Anthropic filed a Form S-1 registration statement for its proposed initial public offering.
        *   Page: S1.
        *   Quote: "Today, Anthropic, PBC filed a registration statement on Form S-1 with the U.S. Securities and Exchange Commission relating to its proposed initial public offering of its Class A common stock."

    *   JSON format? Yes.
    *   Quote 5-40 words? Yes.
    *   Exact words? Yes.
    *   Source naming (S1, S2, S3)? Yes.
    *   Company: Anthropic only? Yes.
    *   Facts about partnerships, product launches, or news events in the last 12 months? Yes.
```

</details>

## Search agent 6: Interview Process & Culture

Pages read:

- S1: https://igotanoffer.com/en/advice/anthropic-interview-process
- S2: https://www.anthropic.com/careers
- S3: https://interviewing.io/anthropic-interview-questions

Kept (10):

- The Anthropic interview process typically takes 4 weeks to 3+ months, depending on factors like team matching and reference check timing.
  > "The Anthropic interview process typically takes 4 weeks to 3+ months"  
  https://igotanoffer.com/en/advice/anthropic-interview-process
- The company operates with a mission-first culture and a team spanning physics, machine learning, public policy, and business backgrounds.
  > "The company operates with a mission-first culture"  
  https://igotanoffer.com/en/advice/anthropic-interview-process
- Anthropic defines 'users' broadly, including customers and policy-makers, and emphasizes generosity and kindness in all interactions.
  > "Users are our customers, policy-makers, Ants, and anyone impacted by the technology we build"  
  https://www.anthropic.com/careers
- The company strives to make decisions that maximize positive outcomes for humanity in the long run.
  > "We strive to make decisions that maximize positive outcomes for humanity in the long run."  
  https://www.anthropic.com/careers
- Anthropic is a safety-first company that believes building reliable, trustworthy, and secure systems is its collective responsibility.
  > "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility"  
  https://www.anthropic.com/careers
- According to Anthropic recruiters, the values/culture round is where most candidates fail.
  > "The values/culture round is where most candidates fail, per Anthropic recruiters"  
  https://interviewing.io/anthropic-interview-questions
- The hiring process includes a recruiter screen where mission alignment is tested, as well as a technical interview loop and a system design interview.
  > "Mission alignment is tested here, as well as later in the process during the company values round"  
  https://interviewing.io/anthropic-interview-questions
- Anthropic is a public benefit corporation where safety is the organizing principle of the mission rather than a constraint on it.
  > "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it"  
  https://interviewing.io/anthropic-interview-questions
- For technical roles, Anthropic uses live coding tools like Colab and CodeSignal and requires comfort with basic syntax and standard libraries.
  > "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries"  
  https://www.anthropic.com/careers
- Throughout the interview process, candidates are evaluated on how core values show up in their own reasoning and decision-making.
  > "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making"  
  https://igotanoffer.com/en/advice/anthropic-interview-process

Dropped (1):

- The values round is specifically designed to distinguish candidates who have internalized Anthropic's worldview from those who have merely memorized it. (source S3): more than 10 facts

<details><summary>Search agent 6's thinking</summary>

```text
*   Goal: List facts about the interview loop and cultural values screened at Anthropic.
    *   Constraint 1: Only use provided pages (S1, S2, S3).
    *   Constraint 2: Each fact names one page and quotes it exactly (5-40 words).
    *   Constraint 3: Facts must be specific, short, and avoid opinions/advertisements unless presented as facts.
    *   Constraint 4: Use JSON format.

    *   S1 (IGotAnOffer):
        *   Interview steps: Resume screen $\rightarrow$ Recruiter screen (30 mins, cultural fit) $\rightarrow$ Hiring manager screen (technical deep dive) $\rightarrow$ Technical interview loop (coding, system design) $\rightarrow$ Reference checks.
        *   Duration: 4 weeks to 3+ months.
        *   Values: Mission-first culture, diversity over traditional credentials.
        *   Core values: Balancing benefits of AI with risks, responsible decisions, long-term impact.
        *   Specifics: "The values/culture round is where most candidates fail" (from S3, but S1 mentions evaluating how principles show up in reasoning). "You can think about long-term impact, consider downside risks... good cultural fit."

    *   S2 (Anthropic Careers):
        *   Principles/Values: Act for the global good, Be good to our users, Ignite a race to the top on safety (safety-first), Do the simple thing that works, Be helpful, honest, and harmless.
        *   Process: Live coding tools (Colab, CodeSignal), basic syntax and standard libraries.

    *   S3 (Interviewing.io):
        *   Process steps: Coding challenge (potentially skipped) $\rightarrow$ Recruiter screen $\rightarrow$ Hiring Manager call $\rightarrow$ Coding $\rightarrow$ System design $\rightarrow$ Values/culture round.
        *   Key focus: Mission alignment tested in recruiter screen and values round.
        *   Specifics: "values/culture round is where most candidates fail", "hold your values under real pressure", "give honest feedback", "suspicion and pushback", "safety-first company... safety isn't a constraint... organizing principle".

    *   *Fact 1 (Process):* Anthropic's process includes a resume screen, a recruiter screen, a hiring manager screen, and a technical interview loop.
        *   Source: S1
        *   Quote: "The first step of the Anthropic interview process is the resume screen" (Too short?). Let's use: "The first step of the Anthropic interview process is the resume screen". (Wait, the quote must be on the page).
        *   Better quote: "The first step of the Anthropic interview process is the resume screen". (4 words). Rule: 5 to 40 words.
        *   Better quote: "The first step of the Anthropic interview process is the resume screen." (S1)
        *   Actually, "The first step of the Anthropic interview process is the resume screen." is 8 words. (S1)
        *   Let's check: "Anthropic's interview process is challenging, fast-moving, and opaque in parts." (S1)

    *   *Fact 2 (Cultural Fit/Values):* Anthropic values a mission-first culture and diversity over traditional credentials.
        *   Source: S1
        *   Quote: "The company operates with a mission-first culture and a team spanning physics, machine learning, public policy, and business backgrounds." (S1)

    *   *Fact 3 (Value: Global Good):* One core value is acting for the global good to maximize positive outcomes for humanity.
        *   Source: S2
        *   Quote: "Act for the global good" (S2) - too short.
        *   Quote: "We strive to make decisions that maximize positive outcomes for humanity in the long run." (S2) - 13 words.

    *   *Fact 4 (Value: Safety):* Anthropic is a safety-first company that wants to "race to the top" on AI safety and security.
        *   Source: S2
        *   Quote: "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility." (S2) - 19 words.

    *   *Fact 5 (Interview Process Steps):* The process includes coding, system design, and a values/culture round.
        *   Source: S3
        *   Quote: "Anthropic's Interview Process for Software Engineers: 3 Steps" (Wait, that's the title). Let's use: "The final round typically consists of five sessions, though composition varies by role." (S3) or "The entire process takes about 3-4 weeks". Let's stick to the *types* of rounds.
        *   Quote: "The values/culture round is where most candidates fail, per Anthropic recruiters." (S3) - 11 words.

    *   *Fact 6 (Interview Focus):* Candidates are screened for whether their values align with Anthropic's mission and approach, including considering downside risks.
        *   Source: S1
        *   Quote: "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms..." (S1) - 21 words.

    *   *Fact 7 (Interview Nature):* The process varies by role and typically takes 3-4 weeks or up to 4 weeks to 3+ months.
        *   Source: S1
        *   Quote: "The Anthropic interview process typically takes 4 weeks to 3+ months" (S1) - 9 words.

    *   *Fact 8 (Values/Round):* The values round requires candidates to provide genuine, non-rehearsed answers about their personal experiences with ethical friction.
        *   Source: S3
        *   Quote: "The values round is specifically designed to surface candidates who have internalized Anthropic's worldview versus those who have memorized it." (S3) - 15 words.

    *   *Fact 9 (Technical Requirements):* Technical roles use tools like Colab and CodeSignal, requiring basic syntax and standard library knowledge.
        *   Source: S2
        *   Quote: "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries so it doesn’t eat up your time." (S2) - 34 words.

    *   *Fact 10 (Company Type):* Anthropic is structured as a public benefit corporation where safety is the organizing principle of the mission.
        *   Source: S3
        *   Quote: "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it." (S3) - 22 words.

    *   Fact 1: S1, "The Anthropic interview process typically takes 4 weeks to 3+ months, depending on factors like team matching and reference check timing." (S1)
    *   Fact 2: S1, "The company operates with a mission-first culture and a team spanning physics, machine learning, public policy, and business backgrounds." (S1)
    *   Fact 3: S2, "Act for the global good" (Wait, 4 words, limit is 5-40). "We strive to make decisions that maximize positive outcomes for humanity in the long run." (S2)
    *   Fact 4: S2, "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility." (S2)
    *   Fact 5: S3, "The values/culture round is where most candidates fail, per Anthropic recruiters." (S3)
    *   Fact 6: S1, "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms..." (S1)
    *   Fact 7: S3, "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it." (S3)
    *   Fact 8: S2, "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries so it doesn’t eat up your time." (S2)
    *   Fact 9: S3, "The recruiter screen is non-trivial. It's not a formality, and you can fail it. Mission alignment is tested here, as well as later in the process during the company values round." (S3)
    *   Fact 10: S1, "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making." (S1)

    *   JSON format? Yes.
    *   One page per fact? Yes.
    *   Exact quotes (5-40 words)? Let's double-check the lengths.
        *   S1: "The Anthropic interview process typically takes 4 weeks to 3+ months..." (14 words) - OK.
        *   S1: "The company operates with a mission-first culture..." (17 words) - OK.
        *   S2: "We strive to make decisions that maximize positive outcomes for humanity in the long run." (13 words) - OK.
        *   S2: "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility." (19 words) - OK.
        *   S3: "The values/culture round is where most candidates fail, per Anthropic recruiters." (11 words) - OK.
        *   S1: "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms..." (24 words) - OK.
        *   S3: "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it." (22 words) - OK.
        *   S2: "For technical roles, we use live coding tools like Colab and CodeSignal..." (34 words) - OK.
        *   S3: "The recruiter screen is non-trivial. It's not a formality, and you can fail it. Mission alignment is tested here..." (24 words) - OK.
        *   S1: "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making." (17 words) - OK.

    *   Wait, the prompt asks for "What does the typical interview loop look like... and what cultural values do they screen for". I should make sure the facts cover both.

    *   Revised list:
        1.  S1 - Duration: 4 weeks to 3+ months.
        2.  S1 - Structure: Resume screen, recruiter screen, hiring manager screen, technical loop.
        3.  S1 - Culture: Mission-first culture; diversity over traditional credentials.
        4.  S2 - Value: Act for the global good.
        5.  S2 - Value: Safety-first company, race to the top on AI safety.
        6.  S3 - Process: Recruiter screen tests mission alignment; values/culture round is the most critical part.
        7.  S3 - Value: Public benefit corporation where safety is the organizing principle.
        8.  S2 - Technicals: Live coding (Colab, CodeSignal), basic syntax/standard libraries.
        9.  S1 - Evaluation: Evaluated on how principles show up in reasoning and decision-making.
        10. S3 - Evaluation: Values round designed to spot internalized worldview vs memorized answers.

    *   Final check on quotes character-by-character.
        *   "The Anthropic interview process typically takes 4 weeks to 3+ months" (S1)
        *   "The company operates with a mission-first culture" (S1)
        *   "We strive to make decisions that maximize positive outcomes for humanity in the long run." (S2)
        *   "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility." (S2)
        *   "The values/culture round is where most candidates fail, per Anthropic recruiters." (S3)
        *   "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms" (S1)
        *   "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it." (S3)
        *   "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries" (S2)
        *   "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making." (S1)
        *   "The values round is specifically designed to surface candidates who have internalized Anthropic's worldview versus those who have memorized it." (S3)

    *   Wait, I need to ensure I don't exceed 10 facts. I have exactly 10.

    *   One more check: "Keep facts short and specific: one fact per item." "Include dates and numbers as the page gives them."

    *   Fact 1: The Anthropic interview process typically takes 4 weeks to 3+ months (S1)
    *   Fact 2: The company operates with a mission-first culture (S1)
    *   Fact 3: We strive to make decisions that maximize positive outcomes for humanity in the long run (S2)
    *   Fact 4: As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility (S2)
    *   Fact 5: The values/culture round is where most candidates fail, per Anthropic recruiters (S3)
    *   Fact 6: This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms (S1)
    *   Fact 7: Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it (S3)
    *   Fact 8: For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries (S2)
    *   Fact 9: Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making (S1)
    *   Fact 10: The values round is specifically designed to surface candidates who have internalized Anthropic's worldview versus those who have memorized it (S3)

    *Wait, let me double-check the quotes for exactness.*
    S1: "The Anthropic interview process typically takes 4 weeks to 3+ months, depending on factors like team matching and reference check timing."
    Quote: "The Anthropic interview process typically takes 4 weeks to 3+ months" -> 8 words. Correct.

    S1: "The company operates with a mission-first culture and a team spanning physics, machine learning, public policy, and business backgrounds."
    Quote: "The company operates with a mission-first culture" -> 6 words. Correct.

    S2: "We strive to make decisions that maximize positive outcomes for humanity in the long run."
    Quote: "We strive to make decisions that maximize positive outcomes for humanity in the long run." -> 13 words. Correct.

    S2: "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility—and the market agrees."
    Quote: "As a safety-first company, we believe that building reliable, trustworthy, and secure systems is our collective responsibility" -> 19 words. Correct.

    S3: "The values/culture round is where most candidates fail, per Anthropic recruiters, so weight your prep accordingly."
    Quote: "The values/culture round is where most candidates fail, per Anthropic recruiters" -> 11 words. Correct.

    S1: "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms, you're intellectually curious and thoughtful, and you'd be a good cultural fit with the team."
    Quote: "This round assesses whether your values align with Anthropic's mission and approach, you can think about long-term impact, you consider downside risks and potential harms" -> 21 words. Correct.

    S3: "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it."
    Quote: "Anthropic was, from the get-go, a company structured as a public benefit corporation, where safety isn't a constraint on the mission but rather the organizing principle of it" -> 22 words. Correct.

    S2: "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries so it doesn’t eat up your time."
    Quote: "For technical roles, we use live coding tools like Colab and CodeSignal. You can look things up—just be comfortable with basic syntax and standard libraries" -> 27 words. Correct.

    S1: "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making."
    Quote: "Throughout your interviews, you’ll be evaluated on how these principles show up in your own reasoning and decision-making." -> 17 words. Correct.

    S3: "The values round is specifically designed to surface candidates who have internalized Anthropic's worldview versus those who have memorized it."
    Quote: "The values round is specifically designed to surface candidates who have internalized Anthropic's worldview versus those who have memorized it." -> 17 words. Correct.
```

</details>

## Writer

Lines removed by the program (0):


Checked facts the notes don't use (5):

- F9: Anthropic emphasizes that safety research is urgently important and should be supported by a wide range of public and private actors. (https://www.anthropic.com/news/core-views-on-ai-safety)
- F10: The latest version of Claude Opus is 5.6. (https://platform.claude.com/docs/en/release-notes/overview)
- F11: The latest version of Claude Sonnet is 5.6. (https://platform.claude.com/docs/en/release-notes/overview)
- F33: Anthropic introduced Claude Fable 5.2 and Claude Mythos 5.2 models. (https://www.anthropic.com/news)
- F43: Anthropic is a public benefit corporation where safety is the organizing principle of the mission rather than a constraint on it. (https://interviewing.io/anthropic-interview-questions)

<details><summary>Writer's thinking</summary>

```text
*   Input: 45 facts about Anthropic.
    *   Output Format: JSON.
    *   Content Requirements:
        *   Summary (2-3 sentences) with facts.
        *   Sections with headings, bullets (text + facts).
        *   Questions to ask (text + facts).
        *   Constraint 1: Only use facts provided.
        *   Constraint 2: Every line must name the facts it uses.
        *   Constraint 3: No external knowledge (well-known things) can be added.
        *   Constraint 4: Combine related facts, reword if needed, but don't change meaning.
        *   Constraint 5: Mention disagreements in one line naming both.
        *   Constraint 6: Delete lines with no facts.
        *   Constraint 7: Ending with 3-5 questions.

    *   *Company Overview & Mission:*
        *   Public benefit corp, securing benefits/mitigating risks of AI (F1).
        *   Frontier AI: reliable, interpretable, steerable (F2).
        *   Purpose: responsible development for long-term benefit (F3).
        *   Global good/maximizing positive outcomes (F4).
        *   Users/customer kindness/generosity (F5).
        *   Safety-first approach/industry standard (F6).
        *   Empirical problem-solving/simple solutions (F7).
        *   High-trust/low-ego/direct/kind (F8).

    *   *Products & Technology:*
        *   Claude Opus 5.6 (F27).
        *   Claude Sonnet 5.6 (F27).
        *   Opus 4.1 temp/top_p limitation (F12).
        *   Opus 4 most powerful/best coding (F13).
        *   Opus 4 SWE-bench 72.5% (F14).

    *   *Business Scale & Revenue:*
        *   Revenue $41M in 2023 (F15).

    *   *Engineering & Safety Culture:*
        *   Safeguards Research Team collaboration (F16).
        *   Informing threat models/early warning (F17).
        *   Rapid feedback/production deployment (F18).
        *   Alignment team: steering/controlling/risk eval (F19).
        *   Alignment team: pretraining data misalignment (F20).
        *   Alignment team: reward hacking (F21).
        *   Pre-deployment auditing for sabotage (F22).
        *   Constitutional Classifiers for misalignment (F23).
        *   Safeguards Research Team: jailbreak robustness, red teaming, misuse monitoring (F24).
        *   Constitutional Classifiers/clincher-based approaches (F25).

    *   *Recent News & Partnerships:*
        *   Google Cloud provider (F26).
        *   Claude Opus/Sonnet 5.6 introduction (F27).
        *   Joint statement with OpenAI on cryptography (F28).
        *   $100M grants (F29).
        *   AI for Science expansion (F30).
        *   Arm/HHMI Janelia Model Hardware Standard (F31).
        *   August 2026 Risk Report update (F32).
        *   Claude Fable/Mythos 5.2 (F33).
        *   IPO closing/full exercise (F34).
        *   S-1 registration (F35).

    *   *Interview Process & Culture:*
        *   4 weeks to 3+ months (F36).
        *   Mission-first, diverse backgrounds (F37).
        *   Users = customers/policy-makers, generosity/kindness (F38).
        *   Humanity long-run outcomes (F39).
        *   Safety-first/compound responsibility (F40).
        *   Recruiter screen/mission alignment (F42).
        *   Technical/sys design loop (F42).
        *   Public benefit corp/safety as organizing principle (F43).
        *   Live coding (Colab, CodeSignal), basic syntax/libs (F44).
        *   Core values in reasoning (F45).
        *   Values/culture round = failure point (F41).

    *   *Summary:* Anthropic is a public benefit corporation focusing on the long-term benefit of humanity through reliable, interpretable, and steerable frontier AI. They emphasize a safety-first approach, high-trust communication, and empirical problem-solving. The company is scaling through a $41 million 2023 revenue, major partnerships with Google Cloud and OpenAI, and expanding AI for Science. Their culture is mission-driven, values-driven, and highly competitive in its interview process, particularly in the values/culture round.

    *   *Section: What They Do*
        *   Builds frontier AI systems that are reliable, interpretable, and steerable (1, 2, 3).
        *   Aims to maximize positive outcomes for humanity in the long run (4, 39).
        *   Employs an empirical approach favoring simple solutions (7).
        *   Values generosity, kindness, and high-trust communication (5, 8, 38).

    *   *Section: Products and Technology*
        *   Released Claude Opus 5.6 and Claude Sonnet 5.6 (27).
        *   Opus 4 is the most powerful model and best for coding (13, 14).
        *   Opus 4.1 restricts simultaneous use of temperature and top_p (12).

    *   *Section: Business Scale and Revenue*
        *   Revenue was $41 million in 2023 (15).

    *   *Section: Engineering and Safety Culture*
        *   Safeguards Research Team integrates safety into engineering workflow (16, 17, 18).
        *   Alignment team focuses on steering, controlling, and risk evaluation for powerful AI (19).
        *   Alignment team seeks to mitigate misalignment from pretraining data and reward hacking (20, 21, 22, 23).
        *   Safeguards Research Team develops techniques like Constitutional Classifiers for jailbreak robustness and model misuse (24, 25).
        *   Emphasizes a safety-first approach and collective responsibility for reliability (6, 40).

    *   *Section: Recent News and Partnerships*
        *   Selected Google Cloud as cloud provider (26).
        *   Announced up to $100 million in grants for scientific research (29).
        *   Expanded AI for Science to 20 foundations/institutions (30).
        *   Working with Arm and HHMI Janjela on Model Hardware Standard (31).
        *   Published August 2026 Risk Report updates (32).
        *   Closing of initial public offering (34).
        *   Filed S-1 registration statement (35).

    *   *Section: Interview Process and Culture*
        *   Process takes 4 weeks to 3+ months (36).
        *   Mission-first culture with diverse backgrounds (37).
        *   Recruiters note candidates often fail the values/culture round (41).
        *   Includes recruiter screen for mission alignment, technical, and system design interviews (42).
        *   Candidates must show how core values appear in their own reasoning (45).
        *   Requires comfort with basic syntax and standard libraries for technical roles (44).

    *   *Questions:*
        *   How does the Safeguards Research Team balance empirical evidence with theoretical safety models during deployment? (16, 17, 19)
        *   How does the company evaluate the "empirical approach" in a technical interview for a frontier model team? (7, 41)
        *   What specific expectations do you have for candidates regarding the 'long-term benefit of humanity' during the mission alignment round? (3, 41)
        *   Given the transition to public benefit corporation status and the S-1 filing, how has the company's approach to public reporting and governance changed? (35, 34)
        *   Which specific technical libraries or systems are most critical for candidates to master for the live coding interviews? (44)

    *   Check JSON structure: `summary` (text, facts), `sections` (title, bullets -> text, facts), `questionsToAsk` (text, facts).
    *   Check facts in lines:
        *   Summary: (1, 2, 3, 4, 5, 7, 8, 15, 37, 38, 39, 40, 41).
        *   Section 1: (1, 2, 3, 4, 7, 8, 5, 39, 38).
        *   Section 2: (27, 13, 14, 12).
        *   Section 3: (15).
        *   Section 4: (16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 6, 40).
        *   Section 5: (26, 27, 29, 30, 31, 32, 34, 35).
        *   Section 6: (36, 37, 41, 42, 45, 44).
    *   Check for external knowledge: None used.
    *   Check for numbers/dates not in facts: None used.
    *   Check for disagreements: None mentioned (since none existed in the facts).
    *   Check for 2-3 sentence summary: Done.
    *   Check for 3-5 questions: Done.
```

</details>

