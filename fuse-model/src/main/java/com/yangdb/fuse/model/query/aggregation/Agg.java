package com.yangdb.fuse.model.query.aggregation;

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
 * Agg.java - fuse-model - yangdb - 2,016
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

import com.yangdb.fuse.model.Tagged;
import com.yangdb.fuse.model.query.properties.constraint.Constraint;

/**
 * Created by lior.perry on 19/02/2017.
 */
public class Agg extends AggLBase implements Tagged {
    public Agg() {}

    public Agg(int eNum, String eTag,Constraint constraint,  int next) {
        super(eNum);
        seteTag(eTag);
        setCon(constraint);
        setNext(next);
    }

    //region Override Methods
    @Override
    public Agg clone() {
        return clone(geteNum());
    }

    @Override
    public Agg clone(int eNum) {
        Agg clone = new Agg(eNum, eTag, getCon() == null ? null : getCon().clone(), getNext());
        clone.setATag(getATag());
        clone.setPer(getPer() == null ? null : getPer().clone());
        clone.setB(getB());
        return clone;
    }
    //endregion

    //region Properties
    public String geteTag() {
        return this.eTag;
    }

    public void seteTag(String value) {
        this.eTag = value;
    }
    //endregion

    //region Fields
    private String eTag;
    //endregion
}
