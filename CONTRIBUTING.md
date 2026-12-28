# Contributing to Watube

Thanks for wanting to help! Ideas, bug reports, design, code cleanup or deep changes are all welcome. The rules below keep Watube private, stable and easy to review.

> 🇫🇷 La politique IA existe aussi [en français](#version-française).

## AI policy

AI is a tool here, never an author who vouches for itself. What counts is the work a person puts in behind it.

| | |
| :--- | :--- |
| ⛔ **Refused without review** | Raw AI output: code, issues, documentation or reports that nobody has checked, that describe a bug or an API that does not exist, or that their author cannot explain. |
| ✅ **Examined** | A useful contribution that has been checked, verified and tested, and that meets our quality criteria and the rules of this guide. The maintainers study it and test it themselves before they decide. |
| 🧑‍💻 **Expected from you** | Check by hand, proofread every line, and rewrite by hand whatever is unclear, wrong or needlessly long. You answer for the result, not the tool. |
| 🏷️ **Said openly** | State in the pull request whether an AI was used, for what, and how you checked its work. |

**Why so strict?** An AI can write something that looks right and does not work. Human checks and proofreading are what guarantee the quality of the final product, and that it really works on people's phones.

Passing the review does not mean being merged: the final decision always comes after testing. These rules cover code, documentation, translations, issues and pull requests alike.

## Before you start

- **Open an issue first** and discuss the change before you build it. Use the issue templates: issues that bypass them are closed.
- Check the [roadmap](ROADMAP.md): some features are explicitly *not planned*.

## Writing code

- Follow the [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html).
- Keep the build free of warnings.
- **Feature regions:** every piece of code sits under the name of its feature (`// region Share` … `// endregion`, `<!-- region Share -->` in XML), from the list in [FEATURES.md](FEATURES.md). Put new code in the region of its feature; a new feature gets a row in that list. The `FeatureRegionsTest` unit test checks it.
- **Privacy first:** no analytics, no telemetry, no tracking. If a change adds a network request, an identifier or third-party code (Google's above all), say so in the pull request and explain why it is needed.

## Testing

Test thoroughly, on a real device, before opening a pull request, and describe how you tested (device, Android version, steps).

## Commits and pull requests

- Branch in your fork: `git checkout -b feature/your-feature-name`.
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat`, `fix`, `refactor`, `ci`, `chore`), e.g. `feat: add support for 120Hz displays`.
- Open a pull request with a clear description, link its issue and fill in the template, AI disclosure included.

## Translations

Watube shares its string catalogue with the upstream LibreTube project on [Weblate](https://hosted.weblate.org/projects/libretube/#languages).

## No unsolicited outreach

Contributing here is not an invitation to be contacted. Harvesting, profiling or prospecting contributors is refused, and promotional issues or pull requests are closed: see the [No Unsolicited Outreach Policy](NO_UNSOLICITED_OUTREACH_POLICY.md).

## Code of conduct

By taking part, you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

---

## Version française

### Politique IA

Ici, l'IA est un outil, jamais un auteur qui se porte garant de lui-même. Ce qui compte, c'est le travail humain derrière.

| | |
| :--- | :--- |
| ⛔ **Refusé sans examen** | Le contenu généré brut : code, issues, documentation ou rapports que personne n'a contrôlés, qui décrivent un bug ou une API qui n'existe pas, ou que leur auteur ne sait pas expliquer. |
| ✅ **Étudié** | Une contribution utile, contrôlée, vérifiée et testée, qui respecte nos critères de qualité et les règles de ce guide. Les mainteneurs l'étudient et la testent eux-mêmes avant de décider. |
| 🧑‍💻 **Attendu de vous** | Contrôlez à la main, relisez chaque ligne et réécrivez à la main ce qui est confus, faux ou inutilement long. C'est vous qui répondez du résultat, pas l'outil. |
| 🏷️ **Dit clairement** | Indiquez dans la pull request si une IA a été utilisée, pour quoi, et comment vous avez contrôlé son travail. |

**Pourquoi cette exigence ?** Une IA peut produire un texte ou un code qui semble juste et ne fonctionne pas. Le contrôle et la relecture par une personne garantissent la qualité du produit final et son bon fonctionnement sur de vrais téléphones.

Être étudié ne veut pas dire être fusionné : la décision finale vient toujours après les tests. Ces règles valent pour le code, la documentation, les traductions, les issues et les pull requests.

Les autres règles (issue d'abord, conventions Kotlin, zéro avertissement, confidentialité d'abord, tests sur un vrai appareil, Conventional Commits) sont détaillées en anglais plus haut. La prospection et la collecte de données sur les contributeurs sont refusées : voir la [politique dédiée](NO_UNSOLICITED_OUTREACH_POLICY.md#politique-contre-la-prospection-non-sollicitée).
