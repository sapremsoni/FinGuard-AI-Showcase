# Planned user workflows

The current release displays system connectivity. Use **Run check** to refresh the application, database and ML indicators. The planned sequence is to register, add an account, enter transactions or upload a CSV/text PDF, review normalized rows and confirm an import. Dashboard and budget calculations follow the saved records. Review recurring candidates before enabling reminders. Use the labelled simulator for synthetic payments and scenarios. Review alerts and submit corrections when appropriate. Forecasts present estimated ranges. The assistant cites the authorized financial period and figures behind its response. Profile and security screens will expose export, deletion, password reset and session revocation.

## Manage your account

Open **Sign in** to create an account, then sign in with your email and password. **Profile** lets you update your display name and export profile and session details. In **Security**, revoke any of your active sessions, or confirm your password to delete your account. Use **Forgot password?** to request an email link. Development emails are visible in the local Mailpit inbox. Password reset ends existing sessions, so sign in again with the new password.

## Record financial activity

Create a financial account with its currency, opening date and opening balance. Open **Transactions** to record income or an expense, then choose a category or leave it uncategorized. If a record matches an existing transaction, check the existing entry before confirming a separate record. Each account shows its current balance, total income and expenses. Use **Apply filters** after setting search, account, category, direction or date criteria. For amount sorting, choose an account first.

Use **History** to review prior revisions. **Include deleted** makes removed entries available for review. Archive an account or category when you want to keep its records and stop assigning new entries to it. **Export data** downloads a JSON copy of your account, category, transaction and revision data.

## Import a statement or review a PDF

In **Imports**, choose an active account and a UTF-8 CSV or a static text PDF, then select **Prepare preview**. Review the normalized rows, correct the source file if necessary, and select which eligible rows to confirm. Invalid or matching rows stay out of the ledger. Download **Download error report** to review row errors. The import history records which entries were imported, skipped, or matched.

In **Documents**, upload a text PDF and review the detected type, printed field labels and extracted text. Use **Correct extraction** to adjust the classification or fields. **Delete document** removes the extracted record. The file is never available for download from this app. A PDF without a text layer requires a separate text export or a CSV statement for import.

## Explore the financial overview

In **Overview**, choose a date range, account and currency, then apply the filters. **Through date** includes that day. Use the month buttons for common periods. Income, expenses and net savings cover the selected period, and account balances include earlier posting history through the selected end date.

The cash-flow chart shows monthly income and expenses. Expand **Monthly totals** for exact figures. Category and merchant views show how expenses were distributed. **Spending comparison** uses the immediately preceding period of equal length, and **Cash flow health** explains the savings-rate calculation.

## Plan spending and savings

Open **Budgets** to set a monthly limit across expenses or for a category. Review spending, the threshold indicator, and comparison against the prior month. Open **Savings** to create a goal and allocate parts of recorded income to it. Progress reflects changes to that income. In **Recurring**, review payment candidates, confirm or dismiss them, and correct the amount, cadence, or estimated date. Upcoming confirmed payments appear in Overview. Reminder states are shown in the app.

## Virtual banking simulator

Sign in and choose **Simulator**. Create a virtual account with a currency code such as INR and run a **Credit** to add synthetic funds. Use the transaction type menu to simulate a debit, UPI payment, card payment or transfer. A transfer needs a second virtual account in the same currency. Choose a generated scenario to try a normal deposit or purchase or a suspicious high-value payment or transfer. The app generates the scenario amount.

**Simulation history** shows which operations posted and which were declined for insufficient funds. The balance list reflects posted operations. Financial accounts, imports and the analytics dashboard use their own ledger. **Profile** export includes a separate simulation section.
