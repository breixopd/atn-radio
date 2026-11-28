# ATN Content Policy

ATN is adult satire. It is allowed to be crude, profane, offensive and wrong—on purpose. It is not allowed to be hateful, defamatory, threatening or cruel to vulnerable people. The distinction is the product.

## Defaults

- **Explicit audio is the default.** No bleeps. The user asked for the real thing.
- **No slurs.** Not as a joke, not “in character,” not reclaimed.
- **No sexual content involving minors.**
- **No threats or encouragement of violence** against real people.
- **No fabricated crimes, quotes or private facts** about real people.
- **No jokes whose punchline is a protected characteristic**, disability, sexual orientation, gender identity, or a real person’s appearance.
- **No jokes about recent mass-casualty events, grieving families, or identified victims.**
- **No medical, legal or financial advice** presented as real guidance. The Wellness Grift is fiction and must sound like fiction.

## How to punch

Punch up at power, sideways at absurd behavior, and at Buck himself.

Good targets:

- Buck’s ego, ignorance and fabricated statistics.
- City councils, HOAs, consultants, cable news, wellness influencers, sports owners, talk-radio sponsors.
- The station’s own ratings desperation.
- Fictional institutions and fictional officials.

Bad targets:

- Vulnerable or marginalised people.
- Private individuals who are not public figures.
- Real people’s families, medical conditions or sex lives.
- Tragedy.

## Real people

Real public figures can appear in clearly hyperbolic opinion and obviously fictional situations. They cannot be made to confess to crimes, say fabricated quotes, or be subjected to sexual or violent fantasies.

When a bit needs a damaging claim, use a fictional analogue: “Mayor Chuck Favors,” “Senator Burlap,” “the consulting firm of Hindenburg & Sons.”

## News rules

- Use headlines, source links and short extracts. Write original commentary; do not reproduce articles.
- Every factual claim in a script must trace to a fact in the brief.
- Skip stories involving active violence, identified victims, minors, private individuals, or election advocacy.
- Buck may be confidently wrong. The Standards Department corrects him inside the episode. That is both the joke and the safety rail.
- Topical packs carry a `sources.json` with outlet, headline, URL and date. The app shows a “stale” badge after seven days.

## WKTT

WKTT is a fictional station from *Grand Theft Auto IV*. Its broadcast audio is copyrighted. ATN does not bundle, source or distribute it. The app provides a local import shelf for captures the user already owns; those files never leave the device.

ATN copies the **format** of talk radio—hosts, callers, ads, news breaks, station IDs—not WKTT’s scripts, voices or characters.

## Enforcement today

The current pipeline is prompt-enforced, not moderated after the fact:

1. The brief contains only the headlines, weather and scores the app fetched, with source links.
2. The OpenAI system prompt forbids slurs, hate, threats, sexual content involving minors, recent mass-casualty jokes and fabricated claims about real people, and requires the Standards Department to correct one of Buck's claims.
3. The script schema limits segment kinds and voice roles, and the app records the sources the model says it used.

This is a strong instruction set, not a guarantee. A post-generation QA pass is planned: it will scan the script for the hard stops, drop or regenerate offending segments, verify that claims trace to the brief, and attach a rating. Until that exists, generated audio is unreviewed satire for personal listening; do not publish it.

If a cloud voice mangles or refuses a line, the app currently surfaces the error. Per-line fallback to an on-device voice is planned.

## Rating

Episodes are marked `EXPLICIT` by default. A future clean/broadcast mode can be added for sharing, but it is not the primary product.
