# Research log: Anthropic

2026-12-26, model lfm2.5:8b, search searxng

## Plan

Built-in questions used: the planner failed: the model's answer wasn't valid JSON

1. **Overview**: What does the company do, for whom, and where is it based?
   Searches: `what does Anthropic do`, `Anthropic about`
2. **Products**: What are its main products or services, and who are its customers?
   Searches: `Anthropic products`, `Anthropic customers`
3. **Business**: How does it make money, how big is it, and who funds or owns it?
   Searches: `Anthropic revenue business model`, `Anthropic funding OR employees`
4. **Engineering**: What technology does it use, and how do its engineering teams work?
   Searches: `Anthropic engineering blog`, `Anthropic tech stack`
5. **Recent news**: What has happened at the company in the last year?
   Searches: `Anthropic news`
6. **Culture and interviews**: What is its culture like, and what is its interview process?
   Searches: `Anthropic interview process`, `Anthropic culture values`

<details><summary>Planner's thinking</summary>

```text
We need to produce a JSON object with a list of questions (or topics) about Anthropic, covering what an interviewer expects a candidate to know: company's description, products, revenue, etc. Up to 6 questions, each question can have multiple queries (search strings). The requirement: "Split the research into 6 focused questions or fewer." So up to 6. Must include that if a role is given... but no specific role mentioned, so no extra. However we need to cover: what company does and for whom; its products; how it makes money; how big it is (size); engineering/technology; recent news last year; culture and interview process. If a role was given, add question about team or role; but none.

Thus we need at most 6 items, but covering these aspects: maybe combine some topics to reduce number of questions. Perhaps:

1. Company overview: what Anthropic does and who its customers are.
2. Products: list of products and target customers.
3. Business model: revenue streams, how it makes money.
4. Size & scale: employees, funding, market size.
5. Engineering/technology: LLM research, Claude model specifics, tech stack.
6. Recent news: developments in the last year.
7. Culture/interview process.

That would be 7 items, but we have max 6. We could combine "company overview and customers" into one question about target market; and maybe combine size with business model? Or make some overlapping queries within a question count as separate queries for the same question.

The instruction: "Split the research into 6 focused questions or fewer. Cover what an interviewer expects... If a role is given, add a question about that team or role." So we need to produce JSON with key topics each having one or two search queries. It doesn't strictly require exactly six items? It says "or fewer". So up to six.

Thus I can create 6 questions: Company purpose and customers; Products and target customers; Revenue model and financial health; Engineering & technology (LLM research, Claude); Recent news last year; Culture & interview process; maybe team-specific? But we have already 5. That's five. We need a sixth perhaps on something else like product roadmap or location? Maybe "Location & remote work" but not required. Let's include: "Engineering stack and recent research" separate from "recent news"? Actually recent news includes updates, which might be covered in question 6.

Alternatively:

1. What is Anthropic’s core mission and the primary customers it serves?
2. What products or services does Anthropic offer, and to what market segments do they target?
3. How does Anthropic generate revenue and what are its major financial metrics (e.g., valuation, recent funding)?
4. What engineering and technology focus areas define Anthropic’s product development (e.g., LLMs, Claude architecture, infrastructure)?
5. Recent developments or news about Anthropic in the past 12 months?
6. Company culture and typical interview process for new hires?

That covers all required points: mission/customers, products, revenue, engineering/technology, recent news, culture/interview process. That's exactly six questions, each with a search query containing company name.

Thus produce JSON:

{
 "questions": [
  {
   "topic": "Company purpose and customers",
   "question": "What is Anthropic’s core mission and the primary customers it serves?",
   "queries": ["Anthropic mission", "Anthropic customers"]
  },
  {
   "topic": "Products and target markets",
   "question": "Which products or services does Anthropic develop, and who are its main customer segments?",
   "queries": ["Anthropic product line", "Anthropic enterprise customers"]
  },
  {
   "topic": "Revenue model and financial scale",
   "question": "How does Anthropic generate revenue, what is its recent funding or valuation, and how large is the company?",
   "queries": ["Anthropic revenue", "Anthropic funding round 2023", "Anthropic company size employees"]
  },
  {
   "topic": "Engineering focus and technology",
   "question": "What engineering and technical research areas drive Anthropic’s product development (e.g., LLM architecture, Claude improvements)?",
   "queries": ["Anthropic LLM research", "Claude model tech stack"]
  },
  {
   "topic": "Recent news (last 12 months)",
   "question": "What major announcements, partnerships, or milestones has Anthropic reported in the past year?",
   "queries": ["Anthropic recent news 2024", "Anthropic partnership 2023-2024"]
  },
  {
   "topic": "Culture and interview process",
   "question": "What are Anthropic’s company culture values and typical steps in its interview process?",
   "queries": ["Anthropic employee review", "Anthropic interview process new hires"]
  },
  {
   "topic": "Team or role specifics (if applicable)",
   "question": "If the candidate applied for a particular role, what team responsibilities would they have?",
   "queries": ["Anthropic engineering team structure", "Claude product team responsibilities"]
  }
 ]
}

Check that each query contains the company name. Yes: "Anthropic" appears in each.

Thus output JSON.
```

</details>

## Search agent 1: Overview

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Search agent 2: Products

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Search agent 3: Business

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Search agent 4: Engineering

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Search agent 5: Recent news

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Search agent 6: Culture and interviews

Failed: no pages could be read for this question

Pages read:

- (none)

Kept (0):


## Writer

Notes not used: no checked facts to write from

Lines removed by the program (0):


Checked facts the notes don't use (0):


