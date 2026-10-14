import { ApiError } from "next/dist/server/api-utils";
import { AlertBanner } from "../shared/AlertBanner";
import { Button } from "../shared/Button";
import { PageHeading } from "../shared/PageHeading";
import { TextTile } from "../shared/TextTile";


export function SignInFlow() {
    return <div>
          <PageHeading className="ml-10 mb-10"
            title="Welcome to myUNSW Societies"
            subtitle="Find, join and run student societies. Sign in with the student credential in your UNSW wallet"
          />
          <div className="grid items-start gap-x-10 gap-y-8 md:grid-cols-[minmax(0,22rem)_1fr] ml-10">
            <TextTile title="How sign-in works" subtitle="No username or password">
                <ol className="list-inside list-decimal">
                <li>Choose Sign in.</li>
                <li>Scan the QR code with your UNSW wallet.</li>
                <li>Share only the claims requested.</li>
                </ol>
            </TextTile>
            <AlertBanner className="w-3/4" variant="info" title="Only current UNSW students can sign in">
                Expired, revoked or unverifiable credentials are refused.
            </AlertBanner>
            <div>
                <Button >Sign in with student credential</Button>
            </div>
          </div>
        </div>
}
