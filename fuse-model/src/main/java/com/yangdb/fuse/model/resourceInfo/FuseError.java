package com.yangdb.fuse.model.resourceInfo;

/*-
 * #%L
 * fuse-model
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

/*-
 *
 * FuseError.java - fuse-model - yangdb - 2,016
 * org.codehaus.mojo-license-maven-plugin-1.16
 * $Id$
 * $HeadURL$
 * %%
 * Copyright (C) 2016 - 2019 yangdb   ------ www.yangdb.org ------
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

import com.fasterxml.jackson.annotation.JsonInclude;
import com.yangdb.fuse.model.budget.BudgetBreach;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Created by lior.perry on 6/11/2017.
 */
public class FuseError {
    private String errorCode;
    private String errorDescription;
    private String budget;
    private Long limit;
    private String hop;
    private Long retryAfterSeconds;

    public FuseError() {}

    public FuseError(String errorCode, Throwable e) {
        this.errorCode = errorCode;
        StringWriter sw = new StringWriter();
        if(e!=null) {
            e.printStackTrace(new PrintWriter(sw));
            //todo check is in debug mode
            e.printStackTrace();
            this.errorDescription = e.getMessage() != null ? e.getMessage() : sw.toString();
        }
    }

    public FuseError(String errorCode, String errorDescription) {
        this.errorCode = errorCode;
        this.errorDescription = errorDescription;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public void setErrorDescription(String errorDescription) {
        this.errorDescription = errorDescription;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorDescription() {
        return errorDescription;
    }

    /** F12: the traversal budget that ran out ({@code maxNodes}...), on a budget refusal only, else not rendered */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getBudget() {
        return budget;
    }

    public void setBudget(String budget) {
        this.budget = budget;
    }

    /** F12: the limit of the budget (or of the neighbourhood's {@code maxIds}) that ran out, else not rendered */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getLimit() {
        return limit;
    }

    public void setLimit(Long limit) {
        this.limit = limit;
    }

    /** F12: the hop (pattern tag) where the budget ran out, else not rendered */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getHop() {
        return hop;
    }

    public void setHop(String hop) {
        this.hop = hop;
    }

    /** F35.3b: when to ask again, on a cursor another engine task holds for now, else not rendered */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public void setRetryAfterSeconds(Long retryAfterSeconds) {
        this.retryAfterSeconds = retryAfterSeconds;
    }

    @Override
    public String toString() {
        return "FuseError{" +
                "errorCode='" + errorCode + '\'' +
                ", errorDescription='" + errorDescription + '\'' +
                '}';
    }


    /**
     * Q39: an error the caller caused, a query the engine refuses (unsupported or invalid Cypher). It serializes as a
     * plain {@link FuseError}; the HTTP routes answer it with 400 instead of 500.
     */
    public static class Refusal extends FuseError {
        public Refusal() {}

        public Refusal(String errorCode, String errorDescription) {
            super(errorCode, errorDescription);
        }
    }

    /**
     * Q53: a request the engine understood but refuses to finish, a traversal budget that ran out with
     * {@code onBreach: fail} (F26, and the neighbourhood cursor's {@code maxIds}, F29). A {@link Refusal}, the caller's
     * error; the HTTP routes answer it with 422 instead of 400.
     */
    public static class Unprocessable extends Refusal {
        public Unprocessable() {}

        public Unprocessable(String errorCode, String errorDescription) {
            super(errorCode, errorDescription);
        }

        /**
         * F12: the refusal of {@code breach} with its text, and the budget, limit and hop as fields; a neighbourhood
         * too large ({@code maxIds}) carries the limit and the hop only
         */
        public Unprocessable(String errorCode, String errorDescription, BudgetBreach breach) {
            super(errorCode, errorDescription);
            if (breach != null) {
                if (!BudgetBreach.MAX_IDS.equals(breach.getBudget())) {
                    setBudget(breach.getBudget());
                }
                setLimit(breach.getLimit());
                setHop(breach.getHop());
            }
        }
    }

    /**
     * Q47: what the caller asked for is not there (an unknown query); the HTTP routes answer 404 instead of 500
     */
    public static class NotFound extends FuseError {
        public NotFound() {}

        public NotFound(String errorCode, String errorDescription) {
            super(errorCode, errorDescription);
        }
    }

    /**
     * Q46: the request can't be served in the resource's current state (a cursor on a query read back without its
     * plan); the HTTP routes answer 409 instead of 500
     */
    public static class Conflict extends FuseError {
        public Conflict() {}

        public Conflict(String errorCode, String errorDescription) {
            super(errorCode, errorDescription);
        }
    }

    public static class FuseErrorException extends RuntimeException {
        private final FuseError error;

        public FuseErrorException(String message, FuseError error) {
            super(message);
            this.error = error;
        }

        public FuseErrorException(String error,String description) {
            super();
            this.error = new FuseError(error,description);
        }

        public FuseErrorException(FuseError error) {
            super();
            this.error = error;
        }

        public FuseErrorException(String message, Throwable cause, FuseError error) {
            super(message, cause);
            this.error = error;
        }

        public FuseErrorException(String message, Throwable cause) {
            super(message, cause);
            this.error = new FuseError(message,cause);
        }

        public FuseError getError() {
            return error;
        }

        @Override
        public String toString() {
            return "FuseErrorException{" +
                    "error=" + error +
                    '}';
        }
    }
}
