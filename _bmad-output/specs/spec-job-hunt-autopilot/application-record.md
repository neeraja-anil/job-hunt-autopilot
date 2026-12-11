# Application Record

The fields kept for each application (CAP-7, CAP-15). In the table, **user** means the user asked for the field, and **derived** means it's needed to identify a job or keep the record consistent.

An application is created in one of two ways:
- **"Open in Gmail" (CAP-5).** It links to the posting.
- **Added by hand (CAP-15).** It may have no posting.

Either way, the application keeps its own copy of the job details, so applications added by hand are as complete as the rest.

| Field | Source | Notes |
| --- | --- | --- |
| Company | user | Copied onto the application |
| Role title | derived | Copied onto the application |
| Job link | derived | Copied onto the application |
| Work mode and location | user | Remote, hybrid or onsite; filterable |
| Linked posting | derived | Empty for applications added by hand that match no posting. A posting's sources, publish date and first-seen time live on the posting (see the spine) |
| Applied at / channel | derived | Email via Gmail, portal, or both. Portal-only applications are added by hand |
| Resume version sent | user | The stored version chosen at "Open in Gmail" (CAP-8). Empty for manual applications with no resume recorded |
| Hiring contact name and role | user | Or "not found" |
| Hiring contact email | user | If found |
| Hiring contact phone | user | If found. Stored, never used for outreach |
| Referral candidates | user | Name, role, profile link, draft note and message, whether sent |
| Status | user | See status values below |
| Status history | derived | Every change, with time and actor (user or system), never edited |
| Reply received | user | Yes/no, date, who replied |
| Removed | derived | Set when the user removes the application. It is then hidden from every view |

## Status values (confirmed)

`Applied` → `Referral requested` → `Referred` → `Replied` → `Interviewing` → `Offer`

Final states:
- `Rejected`
- `Withdrawn` (the user pulled out)
- `No response`: set automatically when the latest status has been `Applied`, `Referral requested` or `Referred` for 21 days. The user can still move it on.

"Found" and "Drafted" are steps a posting goes through, not application statuses. See the stage machine in the spine (AD-3).
