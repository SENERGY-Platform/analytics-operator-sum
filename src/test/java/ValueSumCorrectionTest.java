/*
 * Copyright 2026 InfAI (CC SES)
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


import com.fasterxml.jackson.databind.ObjectMapper;
import org.infai.ses.senergy.models.DeviceMessageModel;
import org.infai.ses.senergy.models.InputMessageModel;
import org.infai.ses.senergy.models.MessageModel;
import org.infai.ses.senergy.operators.Config;
import org.infai.ses.senergy.operators.Helper;
import org.infai.ses.senergy.operators.Message;
import org.infai.ses.senergy.utils.ConfigProvider;
import org.junit.Assert;
import org.junit.Test;

public class ValueSumCorrectionTest {

    private static final String CONFIG = "{\"inputTopics\":[{\"Name\":\"test\",\"FilterType\":\"DeviceId\"," +
            "\"FilterValue\":\"1\",\"Mappings\":[{\"Dest\":\"value\",\"Source\":\"value.reading.value\"}]}]}";

    private static final String T1 = "2020-01-01T00:10:00Z";

    private Message message(String json, boolean correction) throws Exception {
        return message(json, correction, T1);
    }

    private Message message(String json, boolean correction, String time) throws Exception {
        ConfigProvider.setConfig(new Config(CONFIG));
        DeviceMessageModel device = new ObjectMapper().readValue(json, DeviceMessageModel.class);
        InputMessageModel input = Helper.deviceToInputMessageModel(device, "test");
        input.setInputTime(time);
        if (correction) {
            input.setCorrectionTime(time);
        }
        MessageModel model = new MessageModel();
        model.putMessage("test", input);
        Message message = new Message();
        op.configMessage(message);
        message.setMessage(model);
        return message;
    }

    private static String value(Object v) {
        return "{\"device_id\":\"1\",\"service_id\":\"s\",\"value\":{\"reading\":{\"value\":" + v + "}}}";
    }

    private static String correction(Object v, Object previous) {
        return "{\"device_id\":\"1\",\"service_id\":\"s\",\"value\":" + (v == null ? "null" : "{\"reading\":{\"value\":" + v + "}}")
                + ",\"correction\":{" + (previous == null ? "" : "\"previous\":{\"value\":{\"reading\":{\"value\":" + previous + "}}},") + "\"source\":\"test\"}}";
    }

    private final ValueSum op = new ValueSum();

    private double sumAfter(Message m) {
        op.run(m);
        return (Double) m.getMessage().getOutputMessage().getAnalytics().get("sum");
    }

    @Test
    public void correctionMovesTheSumByTheDifference() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false)), 0.0);
        Assert.assertEquals(9.0, sumAfter(message(value(4), false)), 0.0);
        Message c = message(correction(6, 4), true);
        op.correct(c);
        Assert.assertTrue(c.getMessage().getOutputMessage().getAnalytics().isEmpty());
        Assert.assertNull(c.getMessage().getOutputMessage().getCorrection());
        Assert.assertEquals(14.0, sumAfter(message(value(3), false)), 0.0);
    }

    @Test
    public void deletionRemovesThePreviousValue() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false)), 0.0);
        op.correct(message(correction(null, 5), true));
        Assert.assertEquals(2.0, sumAfter(message(value(2), false)), 0.0);
    }

    @Test
    public void correctionWithoutPreviousIsIgnored() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false)), 0.0);
        op.correct(message(correction(100, null), true));
        op.correct(message(correction(null, null), true));
        Assert.assertEquals(7.0, sumAfter(message(value(2), false)), 0.0);
    }

    @Test
    public void correctionBeforeTheFirstCountedInputIsIgnored() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false, "2020-01-01T00:10:00Z")), 0.0);
        op.correct(message(correction(100, 5), true, "2020-01-01T00:09:00Z"));
        op.correct(message(correction(null, 5), true, "2020-01-01T00:09:59Z"));
        Assert.assertEquals(7.0, sumAfter(message(value(2), false, "2020-01-01T00:11:00Z")), 0.0);
    }

    @Test
    public void correctionAtTheFirstCountedInputIsApplied() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false, "2020-01-01T00:10:00Z")), 0.0);
        op.correct(message(correction(8, 5), true, "2020-01-01T00:10:00Z"));
        Assert.assertEquals(10.0, sumAfter(message(value(2), false, "2020-01-01T00:11:00Z")), 0.0);
    }

    @Test
    public void correctionWithUnknownTimeIsIgnored() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false, "2020-01-01T00:10:00Z")), 0.0);
        op.correct(message(correction(8, 5), true, null));
        Assert.assertEquals(7.0, sumAfter(message(value(2), false, "2020-01-01T00:11:00Z")), 0.0);
    }

    @Test
    public void correctionBeforeAnyRunIsIgnored() throws Exception {
        op.correct(message(correction(8, 5), true, "2020-01-01T00:10:00Z"));
        Assert.assertEquals(2.0, sumAfter(message(value(2), false, "2020-01-01T00:11:00Z")), 0.0);
    }

    @Test
    public void firstInputWithoutTimeMakesCorrectionsIgnored() throws Exception {
        Assert.assertEquals(5.0, sumAfter(message(value(5), false, null)), 0.0);
        op.correct(message(correction(8, 5), true, "2020-01-01T00:12:00Z"));
        Assert.assertEquals(7.0, sumAfter(message(value(2), false, "2020-01-01T00:13:00Z")), 0.0);
    }
}
