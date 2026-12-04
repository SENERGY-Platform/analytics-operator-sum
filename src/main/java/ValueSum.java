/*
 * Copyright 2018 InfAI (CC SES)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */


import org.infai.ses.senergy.exceptions.NoValueException;
import org.infai.ses.senergy.operators.BaseOperator;
import org.infai.ses.senergy.operators.FlexInput;
import org.infai.ses.senergy.operators.Message;
import org.infai.ses.senergy.util.DateParser;

import java.time.Instant;
import java.time.format.DateTimeParseException;

public class ValueSum extends BaseOperator {

    private Double currentValue = 0.0;
    private final long minIntervalSeconds;
    private long intervalStartMillis;
    // time of the first input this instance counted; null while nothing is counted or the time is unknown
    private Instant firstInputTime;
    private boolean counted;


    public ValueSum() {
        super();
        minIntervalSeconds = Long.parseLong(config.getConfigValue("min_interval_seconds", "0"));
    }

    @Override
    public void run(Message message) {
        try {
            currentValue += message.getFlexInput("value").getValue();
            if (!counted) {
                counted = true;
                firstInputTime = parseTime(message.getInputTime().orElse(null));
            }
        } catch (NoValueException e) {
            System.out.println(e.getMessage());
            System.out.println(message.getMessage().getMessages());
        }
        String timestamp = "";
        FlexInput timestampInput = message.getFlexInput("timestamp");
        long timestampMillis = 0;
        if (timestampInput != null) { // required for backwards compatibility
            try {
                timestamp = DateParser.parseDate(message.getFlexInput("timestamp").getString());
                timestampMillis = DateParser.parseDateMills(timestamp);
            } catch (NoValueException e) {
                // ignore
            }
        }
        intervalStartMillis = timestampMillis;
        if (timestampMillis < intervalStartMillis + (minIntervalSeconds * 1000)) {
            // interval not complete
            return;
        }
        message.output("sum", (Math.round(this.currentValue * 1000.0) / 1000.0));
        message.output("timestamp", timestamp);
    }

    /**
     * The sum is exact state: move it by the difference between the corrected and the earlier value. This
     * holds only for points this instance has counted. After a restart the sum starts again without the earlier
     * values, so a correction of a point before the first input counted since the start (or of unknown time)
     * is ignored. Earlier outputs are not corrected, their time is the processing time.
     */
    @Override
    public void correct(Message message) {
        Instant time = parseTime(message.getInputTime().orElse(null));
        if (time == null || firstInputTime == null || time.isBefore(firstInputTime)) {
            System.out.println("ignoring correction at " + message.getInputTime().orElse("unknown time")
                    + ": not within the inputs counted since the start");
            return;
        }
        try {
            FlexInput input = message.getFlexInput("value");
            if (!input.hasPrevious()) {
                System.out.println("ignoring correction without previous value at " + message.getInputTime().orElse("unknown time"));
                return;
            }
            double previous = input.getPrevious();
            currentValue += (message.isDeletion() ? 0.0 : input.getValue()) - previous;
        } catch (NoValueException e) {
            System.out.println("ignoring correction: " + e.getMessage());
        }
    }

    private static Instant parseTime(String time) {
        if (time == null) {
            return null;
        }
        try {
            return Instant.parse(time);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @Override
    public Message configMessage(Message message) {
        message.addFlexInput("value");
        message.addFlexInput("timestamp");
        return message;
    }
}
