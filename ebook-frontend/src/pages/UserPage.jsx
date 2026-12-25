import { LogoutOutlined, UserOutlined } from "@ant-design/icons";
import { Alert, Avatar, Button, Input, Space, Typography } from "antd";
import { Form as RouterForm, useActionData, useLoaderData, useSubmit } from "react-router-dom";
import { clearSavedScrollPositions } from "../components/DashboardLayout";
import { setPageSearch, updateUserProfile } from "../data/appStore";
import { requireAuthSnapshot } from "../routes/authRouteHandlers";

export async function userLoader() {
  const snapshot = requireAuthSnapshot();
  return {
    user: snapshot.user,
    username: snapshot.user.username,
    search: snapshot.searchByPage.user
  };
}

export async function userAction({ request }) {
  requireAuthSnapshot();
  const formData = await request.formData();
  const intent = String(formData.get("intent") || "");
  if (intent === "set-search") {
    setPageSearch("user", String(formData.get("value") || ""));
    return null;
  }

  if (intent === "update-profile") {
    const username = String(formData.get("username") || "").trim();
    const email = String(formData.get("email") || "").trim();
    const signature = String(formData.get("signature") || "").trim();

    if (!username || !email) {
      return {
        status: "error",
        message: "用户名和邮箱不能为空。"
      };
    }

    try {
      await updateUserProfile({ username, email, signature });
      return {
        status: "success",
        message: "个人信息已更新。"
      };
    } catch (error) {
      return {
        status: "error",
        message: error?.message || "更新失败，请稍后再试。"
      };
    }
  }

  return null;
}

// 用户中心页：展示并允许编辑当前登录账户的基本资料。
function UserPage({ user, username, actionData, onLogout }) {
  return (
    <section className="page card" aria-label="用户信息页面">
      <header className="page__header">
        <Typography.Title level={3} className="page__title">个人资料</Typography.Title>
        <Space size={8}>
          <Button danger icon={<LogoutOutlined />} onClick={onLogout}>退出登录</Button>
          <Button type="primary" htmlType="submit" form="profile-form">保存修改</Button>
        </Space>
      </header>

      <section className="page__section" aria-label="基本信息">
        <div className="profile-identity">
          <Avatar size={44} shape="square" icon={<UserOutlined />} className="profile-identity__avatar" />
          <div className="profile-identity__meta">
            <div className="profile-identity__name">{username}</div>
            <div className="profile-identity__sub">
              {user.email} · {user.level}
            </div>
          </div>
        </div>
        <RouterForm id="profile-form" method="post" className="profile-form">
          <input type="hidden" name="intent" value="update-profile" />
          <Space orientation="vertical" size={12} className="profile-form__stack">
            <div className="profile-form__field">
              <Typography.Text type="secondary">用户名</Typography.Text>
              <Input name="username" defaultValue={username} required />
            </div>
            <div className="profile-form__field">
              <Typography.Text type="secondary">邮箱</Typography.Text>
              <Input name="email" type="email" defaultValue={user.email} required />
            </div>
            <div className="profile-form__field">
              <Typography.Text type="secondary">个性签名</Typography.Text>
              <Input.TextArea
                name="signature"
                defaultValue={user.signature || ""}
                placeholder="介绍一下自己吧"
                autoSize={{ minRows: 3, maxRows: 6 }}
              />
            </div>
            <div className="profile-form__field">
              <Typography.Text type="secondary">会员等级</Typography.Text>
              <Typography.Text strong>{user.level}</Typography.Text>
            </div>
          </Space>
          {actionData?.message && (
            <Alert
              type={actionData.status === "error" ? "error" : "success"}
              message={actionData.message}
              showIcon
            />
          )}
        </RouterForm>
      </section>
    </section>
  );
}

export function UserRoute() {
  const data = useLoaderData();
  const actionData = useActionData();
  const submit = useSubmit();

  return (
    <UserPage
      user={data.user}
      username={data.username}
      actionData={actionData}
      onLogout={() => {
        clearSavedScrollPositions();
        submit(null, { method: "post", action: "/logout" });
      }}
    />
  );
}

export default UserPage;
